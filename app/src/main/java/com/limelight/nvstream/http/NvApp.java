package com.limelight.nvstream.http;

import com.limelight.LimeLog;

import java.util.List;

public class NvApp {
    /** Only accepts input for the game that is running. Apollo lists it if its input only mode is on. */
    public static final String REMOTE_INPUT_UUID = "8CB5C136-DA67-4F99-B4A1-F9CD35005CF4";
    /** The same of Vibepollo, a fork of Apollo. It is always in the list and does not depend on that mode. */
    public static final String VIBEPOLLO_REMOTE_INPUT_UUID = "9a1c5a25-58fe-40e0-b9aa-7d3f00000006";
    /** Vibepollo lists the game that another device has started a second time, with this UUID. */
    public static final String VIBEPOLLO_RUNNING_GAME_UUID = "9a1c5a25-58fe-40e0-b9aa-7d3f00000007";
    private String appName = "";
    private String appUUID = "";
    private int appId;
    private int appIndex;
    private boolean initialized;
    private boolean hdrSupported;
    private NvApp original = this;
    
    public NvApp() {}
    
    public NvApp(String appName) {
        this.appName = appName;
    }
    
    public NvApp(String appName, String appUUID, int appId, boolean hdrSupported) {
        this.appName = appName;
        this.appUUID = appUUID;
        this.appId = appId;
        this.hdrSupported = hdrSupported;
        this.initialized = true;
    }
    
    public void setAppName(String appName) {
        this.appName = appName;
    }

    public void setAppUUID(String appUUID) {
        this.appUUID = appUUID;
    }
    
    public void setAppId(String appId) {
        try {
            this.appId = Integer.parseInt(appId);
            this.initialized = true;
        } catch (NumberFormatException e) {
            LimeLog.warning("Malformed app ID: "+appId);
        }
    }

    public void setAppIndex(String appIndex) {
        try {
            this.appIndex = Integer.parseInt(appIndex);
            this.initialized = true;
        } catch (NumberFormatException e) {
            LimeLog.warning("Malformed app index: "+appIndex);
        }
    }

    public void setAppId(int appId) {
        this.appId = appId;
        this.initialized = true;
    }

    public void setAppIndex(int appIndex) {
        this.appIndex = appIndex;
    }

    public void setHdrSupported(boolean hdrSupported) {
        this.hdrSupported = hdrSupported;
    }
    
    public String getAppName() {
        return this.appName;
    }

    public String getAppUUID() {
        return this.appUUID;
    }
    
    public int getAppId() {
        return this.appId;
    }

    public int getAppIndex() {
        return this.appIndex;
    }

    public boolean isHdrSupported() {
        return this.hdrSupported;
    }
    
    /** Whether this is not a game, but only accepts input for the one that another device shows. */
    public boolean isRemoteInput() {
        return isRemoteInput(appUUID);
    }

    public static boolean isRemoteInput(String appUUID) {
        return REMOTE_INPUT_UUID.equalsIgnoreCase(appUUID) || VIBEPOLLO_REMOTE_INPUT_UUID.equalsIgnoreCase(appUUID);
    }

    /** Whether this only stands for the running game, which is in the list with its own UUID as well. */
    public boolean isRunningGame() {
        return VIBEPOLLO_RUNNING_GAME_UUID.equalsIgnoreCase(appUUID);
    }

    /** The game that this is a copy of, or this itself. */
    public NvApp getOriginal() {
        return original;
    }

    /** Finds the games that the copies in the list of a host stand for. */
    static void findOriginals(List<NvApp> apps) {
        for (NvApp copy : apps) {
            if (!copy.isRunningGame()) {
                continue;
            }
            for (NvApp app : apps) {
                if (!app.isRunningGame() && app.getPlainName().equals(copy.getPlainName())) {
                    copy.original = app;
                    break;
                }
            }
        }
    }

    /** The name without the spaces and invisible characters that some hosts add to sort their list. */
    public String getPlainName() {
        return appName.replaceAll("^[\\s\u200B\u200C]+", "");
    }

    public boolean isInitialized() {
        return this.initialized;
    }

    @Override
    public String toString() {
        StringBuilder str = new StringBuilder();
        str.append("Name: ").append(appName).append("\n");
        str.append("UUID: ").append(appUUID).append("\n");
        str.append("ID: ").append(appId).append("\n");
        str.append("HDR Supported: ").append(hdrSupported ? "Yes" : "Unknown").append("\n");
        return str.toString();
    }
}
