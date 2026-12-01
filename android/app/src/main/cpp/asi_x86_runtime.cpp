#include "asi_x86_runtime.h"

#include <unicorn/unicorn.h>
#include <android/log.h>
#include <algorithm>
#include <array>
#include <chrono>
#include <cstdarg>
#include <stdexcept>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iterator>
#include <map>
#include <string>
#include <thread>
#include <vector>
#include <unistd.h>
#include <sys/syscall.h>

namespace {
constexpr uint32_t kPage = 0x1000;
constexpr uint32_t kStackBase = 0x7f000000;
constexpr uint32_t kStackSize = 0x00100000;
constexpr uint32_t kThunkBase = 0x70000000;
constexpr uint32_t kThunkSize = 0x00100000;
constexpr uint32_t kReturnSentinel = kStackBase + kStackSize - 16;
constexpr uint64_t kInstructionBudget = 20'000'000;
constexpr size_t kMaxImageBytes = 128u * 1024u * 1024u;

struct ApiStub { std::string module, name; };

uint16_t u16(const std::vector<uint8_t>& b, size_t p) {
    if (p > b.size() || b.size() - p < 2) throw std::runtime_error("Truncated PE16 field");
    return uint16_t(b[p]) | (uint16_t(b[p + 1]) << 8);
}
uint32_t u32(const std::vector<uint8_t>& b, size_t p) {
    if (p > b.size() || b.size() - p < 4) throw std::runtime_error("Truncated PE32 field");
    return uint32_t(b[p]) | (uint32_t(b[p + 1]) << 8) | (uint32_t(b[p + 2]) << 16) | (uint32_t(b[p + 3]) << 24);
}
uint32_t alignUp(uint32_t n, uint32_t a) { return (n + a - 1u) & ~(a - 1u); }
std::string readCString(uc_engine* uc, uint32_t address, size_t max = 512) {
    std::string out;
    for (size_t i = 0; i < max; ++i) {
        char c{};
        if (uc_mem_read(uc, address + static_cast<uint32_t>(i), &c, 1) != UC_ERR_OK)
            throw std::runtime_error("Invalid guest string pointer");
        if (!c) return out;
        out.push_back(c);
    }
    throw std::runtime_error("Unterminated guest string");
}

class AsiX86Machine {
public:
    explicit AsiX86Machine(std::filesystem::path path) : path_(std::move(path)) {}
    ~AsiX86Machine() { if (uc_) uc_close(uc_); }

    bool run() {
        try {
            loadFile();
            checkUc(uc_open(UC_ARCH_X86, UC_MODE_32, &uc_), "uc_open");
            mapAndLoadImage();
            mapRuntimeMemory();
            bindImports();
            uc_hook hook{};
            checkUc(uc_hook_add(uc_, &hook, UC_HOOK_CODE, reinterpret_cast<void*>(codeHook), this, 1, 0), "uc_hook_add");
            if (!entryRva_) {
                log(ANDROID_LOG_WARN, "DLL has no entry point; not initialized");
                return false;
            }
            const uint32_t entry = imageBase_ + entryRva_;
            uint32_t esp = kStackBase + kStackSize - 0x100;
            push(esp, 0);                 // lpReserved
            push(esp, 1);                 // DLL_PROCESS_ATTACH
            push(esp, imageBase_);        // hinstDLL
            push(esp, kReturnSentinel);   // return address
            writeReg(UC_X86_REG_ESP, esp);
            writeReg(UC_X86_REG_EIP, entry);
            writeReg(UC_X86_REG_EFLAGS, 0x202);
            const auto started = std::chrono::steady_clock::now();
            uc_err err = uc_emu_start(uc_, entry, 0xffffffffu, 5'000'000, kInstructionBudget);
            const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - started).count();
            if (err != UC_ERR_OK) throw std::runtime_error(std::string("x86 execution: ") + uc_strerror(err));
            if (!returned_) throw std::runtime_error(stopReason_.empty() ? "DllMain did not return" : stopReason_);
            uint32_t eax{}; checkUc(uc_reg_read(uc_, UC_X86_REG_EAX, &eax), "read EAX");
            if (!eax) throw std::runtime_error("DllMain rejected DLL_PROCESS_ATTACH");
            log(ANDROID_LOG_INFO, "DllMain executed successfully (%lld ms, %llu guest instructions)",
                static_cast<long long>(elapsed), static_cast<unsigned long long>(instructions_));
            return true;
        } catch (const std::exception& e) {
            log(ANDROID_LOG_ERROR, "Execution stopped: %s", e.what());
            return false;
        }
    }

private:
    std::filesystem::path path_;
    uc_engine* uc_{};
    uint32_t preferredBase_{}, imageBase_{}, imageSize_{}, entryRva_{}, importRva_{}, importSize_{}, relocRva_{}, relocSize_{};
    uint32_t nextThunk_{kThunkBase};
    bool returned_{};
    uint64_t instructions_{};
    std::string stopReason_;
    std::vector<uint8_t> file_;
    std::map<uint32_t, ApiStub> stubs_;

    void log(int priority, const char* fmt, ...) const {
        va_list args; va_start(args, fmt); __android_log_vprint(priority, "NFSU2_ASI_EXEC", fmt, args); va_end(args);
    }
    static void checkUc(uc_err e, const char* what) {
        if (e != UC_ERR_OK) throw std::runtime_error(std::string(what) + ": " + uc_strerror(e));
    }
    void writeReg(int reg, uint32_t value) { checkUc(uc_reg_write(uc_, reg, &value), "uc_reg_write"); }
    uint32_t readReg(int reg) { uint32_t value{}; checkUc(uc_reg_read(uc_, reg, &value), "uc_reg_read"); return value; }
    void push(uint32_t& esp, uint32_t value) { esp -= 4; checkUc(uc_mem_write(uc_, esp, &value, 4), "stack write"); }
    void loadFile() {
        std::ifstream in(path_, std::ios::binary);
        if (!in) throw std::runtime_error("Cannot open ASI file");
        file_.assign(std::istreambuf_iterator<char>(in), {});
        if (file_.size() < 0x100 || file_.size() > kMaxImageBytes) throw std::runtime_error("ASI file size is outside limits");
        if (u16(file_, 0) != 0x5a4d) throw std::runtime_error("Missing MZ header");
        const uint32_t nt = u32(file_, 0x3c);
        if (u32(file_, nt) != 0x4550 || u16(file_, nt + 4) != 0x014c || u16(file_, nt + 24) != 0x010b)
            throw std::runtime_error("Expected Windows PE32 x86 DLL");
        if (!(u16(file_, nt + 22) & 0x2000)) throw std::runtime_error("PE image is not marked as DLL");
        const size_t opt = nt + 24;
        entryRva_ = u32(file_, opt + 16);
        preferredBase_ = u32(file_, opt + 28);
        imageSize_ = u32(file_, opt + 56);
        if (!imageSize_ || imageSize_ > kMaxImageBytes) throw std::runtime_error("Invalid PE SizeOfImage");
        importRva_ = u32(file_, opt + 104); importSize_ = u32(file_, opt + 108);
        relocRva_ = u32(file_, opt + 136); relocSize_ = u32(file_, opt + 140);
        imageBase_ = preferredBase_ ? preferredBase_ : 0x10000000;
        log(ANDROID_LOG_INFO, "PE32 DLL accepted: %s base=%08x size=%08x entry=%08x",
            path_.filename().string().c_str(), imageBase_, imageSize_, entryRva_);
    }
    void mapAndLoadImage() {
        checkUc(uc_mem_map(uc_, imageBase_, alignUp(imageSize_, kPage), UC_PROT_ALL), "map PE image");
        const uint32_t nt = u32(file_, 0x3c); const size_t opt = nt + 24;
        const uint32_t headers = u32(file_, opt + 60);
        if (headers > file_.size()) throw std::runtime_error("Invalid PE headers size");
        checkUc(uc_mem_write(uc_, imageBase_, file_.data(), headers), "copy PE headers");
        const uint16_t count = u16(file_, nt + 6); const uint16_t optSize = u16(file_, nt + 20);
        size_t sec = opt + optSize;
        for (uint16_t i = 0; i < count; ++i, sec += 40) {
            const uint32_t vsize = u32(file_, sec + 8), va = u32(file_, sec + 12);
            const uint32_t rawSize = u32(file_, sec + 16), raw = u32(file_, sec + 20);
            if (uint64_t(va) + std::max(vsize, rawSize) > imageSize_ || uint64_t(raw) + rawSize > file_.size())
                throw std::runtime_error("PE section is out of bounds");
            if (rawSize) checkUc(uc_mem_write(uc_, imageBase_ + va, file_.data() + raw, rawSize), "copy PE section");
        }
        if (imageBase_ != preferredBase_) applyRelocations();
    }
    void applyRelocations() {
        if (!relocRva_ || !relocSize_) throw std::runtime_error("Relocation required but PE has no relocation table");
        const int64_t delta = int64_t(imageBase_) - preferredBase_;
        uint32_t cursor = 0;
        while (cursor + 8 <= relocSize_) {
            uint32_t page{}, blockSize{};
            checkUc(uc_mem_read(uc_, imageBase_ + relocRva_ + cursor, &page, 4), "read relocation page");
            checkUc(uc_mem_read(uc_, imageBase_ + relocRva_ + cursor + 4, &blockSize, 4), "read relocation block");
            if (blockSize < 8 || cursor + blockSize > relocSize_) throw std::runtime_error("Invalid relocation block");
            for (uint32_t p = 8; p + 2 <= blockSize; p += 2) {
                uint16_t item{}; checkUc(uc_mem_read(uc_, imageBase_ + relocRva_ + cursor + p, &item, 2), "read relocation");
                const uint16_t type = item >> 12; const uint32_t offset = item & 0x0fff;
                if (type == 0) continue;
                if (type != 3) throw std::runtime_error("Unsupported PE relocation type");
                uint32_t value{}; const uint32_t at = imageBase_ + page + offset;
                checkUc(uc_mem_read(uc_, at, &value, 4), "read relocated value");
                value = static_cast<uint32_t>(int64_t(value) + delta);
                checkUc(uc_mem_write(uc_, at, &value, 4), "write relocated value");
            }
            cursor += blockSize;
        }
    }
    void mapRuntimeMemory() {
        checkUc(uc_mem_map(uc_, kStackBase, kStackSize, UC_PROT_READ | UC_PROT_WRITE), "map x86 stack");
        checkUc(uc_mem_map(uc_, kThunkBase, kThunkSize, UC_PROT_ALL), "map API thunk region");
        uint8_t retCode = 0xcc;
        checkUc(uc_mem_write(uc_, kReturnSentinel, &retCode, 1), "write return sentinel");
    }
    void bindImports() {
        if (!importRva_ || !importSize_) return;
        for (uint32_t desc = 0; desc + 20 <= importSize_; desc += 20) {
            uint32_t fields[5]{};
            checkUc(uc_mem_read(uc_, imageBase_ + importRva_ + desc, fields, sizeof(fields)), "read import descriptor");
            if (!(fields[0] | fields[1] | fields[2] | fields[3] | fields[4])) break;
            const std::string module = readCString(uc_, imageBase_ + fields[3]);
            const uint32_t lookup = imageBase_ + (fields[0] ? fields[0] : fields[4]);
            const uint32_t iat = imageBase_ + fields[4];
            for (uint32_t i = 0; i < 16384; ++i) {
                uint32_t value{}; checkUc(uc_mem_read(uc_, lookup + i * 4, &value, 4), "read import thunk");
                if (!value) break;
                ApiStub api; api.module = module;
                if (value & 0x80000000u) { api.name = "#" + std::to_string(value & 0xffffu); }
                else { api.name = readCString(uc_, imageBase_ + value + 2); }
                if (nextThunk_ + 16 >= kThunkBase + kThunkSize) throw std::runtime_error("Import thunk capacity exceeded");
                const uint32_t thunk = nextThunk_; nextThunk_ += 16;
                uint8_t trap = 0xcc; checkUc(uc_mem_write(uc_, thunk, &trap, 1), "write import trap");
                stubs_.emplace(thunk, api);
                checkUc(uc_mem_write(uc_, iat + i * 4, &thunk, 4), "patch IAT");
            }
        }
        log(ANDROID_LOG_INFO, "Mapped %zu imported API thunks", stubs_.size());
    }
    static void codeHook(uc_engine*, uint64_t address, uint32_t, void* user) {
        auto* self = static_cast<AsiX86Machine*>(user);
        self->onCode(static_cast<uint32_t>(address));
    }
    void onCode(uint32_t address) {
        if (address == kReturnSentinel) { returned_ = true; uc_emu_stop(uc_); return; }
        ++instructions_;
        auto it = stubs_.find(address);
        if (it == stubs_.end()) return;
        const auto& api = it->second;
        const std::string name = api.name;
        uint32_t esp = readReg(UC_X86_REG_ESP), retAddress{};
        checkUc(uc_mem_read(uc_, esp, &retAddress, 4), "read API return address");
        uint32_t eax = 0; uint32_t cleanup = 0;
        if (name == "GetTickCount") { eax = static_cast<uint32_t>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count()); }
        else if (name == "GetCurrentProcessId") { eax = static_cast<uint32_t>(getpid()); }
        else if (name == "GetCurrentThreadId") { eax = static_cast<uint32_t>(syscall(SYS_gettid)); }
        else if (name == "IsDebuggerPresent") { eax = 0; }
        else if (name == "GetLastError") { eax = lastError_; }
        else if (name == "SetLastError") { uint32_t v{}; checkUc(uc_mem_read(uc_, esp + 4, &v, 4), "read SetLastError arg"); lastError_ = v; cleanup = 4; }
        else if (name == "Sleep") { uint32_t ms{}; checkUc(uc_mem_read(uc_, esp + 4, &ms, 4), "read Sleep arg"); std::this_thread::sleep_for(std::chrono::milliseconds(std::min(ms, 2000u))); cleanup = 4; }
        else if (name == "OutputDebugStringA") { uint32_t p{}; checkUc(uc_mem_read(uc_, esp + 4, &p, 4), "read OutputDebugStringA arg"); log(ANDROID_LOG_INFO, "Plugin: %s", readCString(uc_, p).c_str()); cleanup = 4; }
        else {
            stopReason_ = "Unimplemented Windows import: " + api.module + "!" + name;
            log(ANDROID_LOG_ERROR, "%s", stopReason_.c_str());
            uc_emu_stop(uc_); return;
        }
        checkUc(uc_reg_write(uc_, UC_X86_REG_EAX, &eax), "write API result");
        esp += 4 + cleanup;
        checkUc(uc_reg_write(uc_, UC_X86_REG_ESP, &esp), "write API stack");
        checkUc(uc_reg_write(uc_, UC_X86_REG_EIP, &retAddress), "return from API");
    }
    uint32_t lastError_{};
};
} // namespace

bool executeAsiPlugin(const std::filesystem::path& pluginPath) {
    AsiX86Machine machine(pluginPath);
    return machine.run();
}
