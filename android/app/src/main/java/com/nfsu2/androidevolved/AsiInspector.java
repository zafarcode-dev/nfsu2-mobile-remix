package com.nfsu2.androidevolved;

import java.io.File;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

/** Java-only PE32 inspector. Does not load or execute the Windows DLL. */
public final class AsiInspector {
    private AsiInspector() {}

    public static JSONObject inspect(File file) throws Exception {
        if (file == null || !file.isFile()) throw new IOException("Plugin not found");
        AsiPluginInspector.Report report = AsiPluginInspector.inspect(file);
        JSONObject result = new JSONObject();
        result.put("valid", report.validPe32X86);
        result.put("architecture", report.validPe32X86 ? "Windows x86 PE32" : "Unsupported");
        result.put("reason", report.summary);
        JSONArray imports = new JSONArray();
        for (String name : report.imports) imports.put(name);
        result.put("imports", imports);
        return result;
    }
}
