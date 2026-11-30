package com.nfsu2.androidevolved;

public class AsiPlugin {

    public String name;
    public String path;
    public boolean enabled;
    public String status;

    public AsiPlugin(
            String name,
            String path,
            boolean enabled,
            String status
    ) {
        this.name = name;
        this.path = path;
        this.enabled = enabled;
        this.status = status;
    }
}