package com.lunarstar.qpro5ghz;

import android.util.Log;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class HookEntry implements IXposedHookLoadPackage {
    private static final String TAG = "QPro5GHz";
    private static volatile XSharedPreferences prefs;

    private static void log(String msg) {
        Log.i(TAG, msg);
        XposedBridge.log("[" + TAG + "] " + msg);
    }

    private static XSharedPreferences getPrefs() {
        if (prefs == null) {
            prefs = new XSharedPreferences(Prefs.PACKAGE_NAME, Prefs.PREF_NAME);
        }
        prefs.reload();
        return prefs;
    }

    private static boolean isEnabled() {
        return getPrefs().getBoolean(Prefs.KEY_ENABLED, true);
    }

    private static boolean isForce5GhzOn6Ghz() {
        return getPrefs().getBoolean(Prefs.KEY_FORCE_5GHZ_ON_6GHZ, true);
    }

    private static boolean isForce5GhzScc() {
        return getPrefs().getBoolean(Prefs.KEY_FORCE_5GHZ_SCC, true);
    }

    private static boolean shouldAvoidDfs(int staFreq) {
        XSharedPreferences p = getPrefs();
        if (!p.getBoolean(Prefs.KEY_AVOID_DFS, false)) {
            return false;
        }
        boolean onlyOnNon5Ghz = p.getBoolean(Prefs.KEY_AVOID_DFS_ONLY_ON_6GHZ, true);
        return !onlyOnNon5Ghz || !is5GhzFreq(staFreq);
    }

    private static boolean is5GhzFreq(int freq) {
        return freq >= 4900 && freq < 5925;
    }

    private static boolean is6GhzFreq(int freq) {
        return freq >= 5925;
    }

    private static boolean isDfsChannel(int ch) {
        return (ch >= 52 && ch <= 64) || (ch >= 100 && ch <= 144);
    }

    @Override
    public void handleLoadPackage(LoadPackageParam lpparam) throws Throwable {
        if (!"com.oculus.os.cm".equals(lpparam.packageName)) {
            return;
        }

        log("Target process detected: com.oculus.os.cm (Connection Management Service)");

        // Hook 1: Suppress switchLowLatencyBand in WifiStateObserver when enabled
        try {
            Class<?> observerCls = XposedHelpers.findClassIfExists(
                    "com.oculus.os.cm.P2PGroupLeader$WifiStateObserver", lpparam.classLoader);
            if (observerCls != null) {
                XposedHelpers.findAndHookMethod(observerCls, "switchLowLatencyBand", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (isEnabled()) {
                            log("switchLowLatencyBand() called -> BLOCKED (preventing CSA downgrade to 2.4GHz)");
                            param.setResult(null);
                        }
                    }
                });
                log("Successfully hooked P2PGroupLeader$WifiStateObserver.switchLowLatencyBand()");

                XposedHelpers.findAndHookMethod(observerCls, "isLowLatency", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (isEnabled()) {
                            param.setResult(false);
                        }
                    }
                });
                log("Successfully hooked P2PGroupLeader$WifiStateObserver.isLowLatency()");
            } else {
                log("Warning: P2PGroupLeader$WifiStateObserver class not found");
            }
        } catch (Throwable t) {
            log("Error hooking WifiStateObserver: " + t.getMessage());
        }

        // Hook 2: Override getChannelWhenLowLatency, getChannelWhenNotLowLatency, and getNewChannel in P2pChannelManager
        try {
            Class<?> channelMgrCls = XposedHelpers.findClassIfExists(
                    "com.oculus.os.cm.P2pChannelManager", lpparam.classLoader);
            if (channelMgrCls != null) {
                XposedHelpers.findAndHookMethod(channelMgrCls, "getChannelWhenLowLatency",
                        int.class, int.class, String.class, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                                int staFreq = (int) param.args[0];
                                if (!isEnabled() || (is6GhzFreq(staFreq) && !isForce5GhzOn6Ghz())) {
                                    return;
                                }
                                int curFreq = (int) param.args[1];
                                String countryCode = (String) param.args[2];
                                log("getChannelWhenLowLatency(staFreq=" + staFreq + ", curFreq=" + curFreq + ", cc=" + countryCode + ") intercepted -> redirecting to getChannelWhenNotLowLatency()");
                                Object result = XposedHelpers.callStaticMethod(channelMgrCls, "getChannelWhenNotLowLatency",
                                        staFreq, curFreq, countryCode, true);
                                log("getChannelWhenNotLowLatency returned channel: " + result);
                                param.setResult(result);
                            }
                        });
                log("Successfully hooked P2pChannelManager.getChannelWhenLowLatency()");

                XposedHelpers.findAndHookMethod(channelMgrCls, "getChannelWhenNotLowLatency",
                        int.class, int.class, String.class, boolean.class, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                                enforceChannelPolicy(channelMgrCls, param, "getChannelWhenNotLowLatency", 2);
                            }
                        });
                log("Successfully hooked P2pChannelManager.getChannelWhenNotLowLatency()");

                XposedHelpers.findAndHookMethod(channelMgrCls, "getNewChannel",
                        int.class, int.class, boolean.class, boolean.class, String.class, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                                enforceChannelPolicy(channelMgrCls, param, "getNewChannel", 4);
                            }
                        });
                log("Successfully hooked P2pChannelManager.getNewChannel()");
            } else {
                log("Warning: P2pChannelManager class not found");
            }
        } catch (Throwable t) {
            log("Error hooking P2pChannelManager: " + t.getMessage());
        }

        log("All 5GHz controller enforcer hooks successfully installed!");
    }

    private static void enforceChannelPolicy(Class<?> channelMgrCls, XC_MethodHook.MethodHookParam param,
                                             String methodName, int countryArgIndex) {
        if (!isEnabled()) {
            return;
        }
        int staFreq = (int) param.args[0];
        if (is6GhzFreq(staFreq) && !isForce5GhzOn6Ghz()) {
            return;
        }
        int ch = (int) param.getResult();
        boolean avoidDfs = shouldAvoidDfs(staFreq);

        if (is5GhzFreq(staFreq) && isForce5GhzScc()) {
            try {
                int staCh = (int) XposedHelpers.callStaticMethod(channelMgrCls, "getChannelFromFrequency", staFreq);
                if (staCh > 14 && !(avoidDfs && isDfsChannel(staCh))) {
                    if (ch != staCh) {
                        log(methodName + "(staFreq=" + staFreq + ") returned ch=" + ch
                                + " -> enforcing 5GHz SCC ch=" + staCh);
                        param.setResult(staCh);
                    }
                    return;
                }
            } catch (Throwable t) {
                log("Error resolving STA channel for SCC: " + t.getMessage());
            }
        }

        boolean block24 = ch <= 14;
        boolean blockDfs = avoidDfs && isDfsChannel(ch);

        if (block24 || blockDfs) {
            String countryCode = (String) param.args[countryArgIndex];
            int forcedCh = resolveSafe5GHzChannel(channelMgrCls, countryCode, avoidDfs);
            String reason = block24 ? "2.4GHz" : "DFS";
            log(methodName + "(staFreq=" + staFreq + ", cc=" + countryCode + ") returned " + reason
                    + " ch=" + ch + " -> forcing 5GHz ch=" + forcedCh);
            param.setResult(forcedCh);
        }
    }

    private static int resolveSafe5GHzChannel(Class<?> channelMgrCls, String countryCode, boolean avoidDfs) {
        try {
            int safeFreq = (int) XposedHelpers.callStaticMethod(channelMgrCls, "getSafeFrequency", countryCode);
            if (safeFreq < 5000) {
                safeFreq = 5180; // Channel 36 fallback
            }
            int safeCh = (int) XposedHelpers.callStaticMethod(channelMgrCls, "getChannelFromFrequency", safeFreq);
            if (safeCh <= 14 || (avoidDfs && isDfsChannel(safeCh))) {
                log("getSafeFrequency returned disallowed ch=" + safeCh + ", falling back to Ch 36");
                return 36;
            }
            return safeCh;
        } catch (Throwable t) {
            log("Error resolving safe 5GHz channel, defaulting to Ch 36: " + t.getMessage());
            return 36;
        }
    }
}
