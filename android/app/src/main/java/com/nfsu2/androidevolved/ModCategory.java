
package com.nfsu2.androidevolved;

public enum ModCategory {

    ADDON("Add-on"),
    SCRIPTS("Scripts"),
    HUD("HUD"),
    CAR_PARTS("Car Parts");

    private final String displayName;

    ModCategory(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
