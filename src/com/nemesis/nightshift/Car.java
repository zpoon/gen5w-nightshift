package com.nemesis.nightshift;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * The head unit's own services, through its own framework classes: every call is looked up by
 * name, so a firmware that numbers them differently still gets the right one, and one that
 * doesn't have it gets an error instead of some other command.
 *
 * It asks the power controller for two things only: wake me later, and keep me on for now.
 */
final class Car {
    private static final String SYSTEM = "com.hkmc.micom.ISystemService", POWER = "com.hkmc.power.IMicomPowerService",
            BODY = "com.hkmc.bcm.IBCMService", HSCAN = "com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService";
    /** mode 3, as the car's remote climate uses it */
    private static final int KEEP = 3;

    private static Object service(String name, String type, ClassLoader from) throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        if (b == null) throw new IllegalStateException(name + " isn't there");
        String d = (String) Class.forName("android.os.IBinder").getMethod("getInterfaceDescriptor").invoke(b);
        if (!type.equals(d)) throw new IllegalStateException(name + " is a " + d);
        Class<?> stub = Class.forName(type + "$Stub", true, from);
        return stub.getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, b);
    }

    private static Object call(String name, String type, String method, Class<?>[] t, Object... a) throws Exception {
        return call(Car.class.getClassLoader(), name, type, method, t, a);
    }

    private static Object call(ClassLoader from, String name, String type, String method, Class<?>[] t, Object... a) throws Exception {
        Object s = service(name, type, from);
        Method m = Class.forName(type, true, from).getMethod(method, t);
        try {
            return m.invoke(s, a);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    static void timer(boolean on, int minutes) throws Exception {
        if (minutes < 0 || minutes > 15 * 60) throw new IllegalArgumentException("minutes: " + minutes);
        call("com.hkmc.micom.system", SYSTEM, "setDownloadReservationWithMinute",
                new Class<?>[] { boolean.class, int.class, int.class }, on, minutes / 60, minutes % 60);
    }

    static void keepPower(boolean on) throws Exception {
        call("com.hkmc.micom.power", POWER, on ? "requestPwrKeepStart" : "requestPwrKeepStop", new Class<?>[] { int.class }, KEEP);
    }

    static int bootReason() {
        try { return (Integer) call("com.hkmc.micom.system", SYSTEM, "getMicomBootMode", new Class<?>[0]); } catch (Exception e) { return -1; }
    }

    static int ignition() {
        try { return (Boolean) call("com.hkmc.micom.bcm", BODY, "getIGNStatus", new Class<?>[0]) ? 1 : 0; } catch (Exception e) { return -1; }
    }

    private static ClassLoader hcan;

    /** the 12 V battery's level as the car's telematics reads it; -1: this car doesn't say */
    static int battery12v() {
        try {
            if (hcan == null) hcan = (ClassLoader) Class.forName("dalvik.system.PathClassLoader").getConstructor(String.class, ClassLoader.class)
                    .newInstance("/system/framework/com.hkmc.ext.hcan.jar", Car.class.getClassLoader());
            int v = (Integer) call(hcan, "tm_hscan_service", HSCAN, "getBatSoc", new Class<?>[0]);
            if (v > 0 && v <= 100) return v;
        } catch (Exception e) { /* the other one */ }
        try {
            int v = (Integer) call("com.hkmc.micom.bcm", BODY, "getBatSoc_M", new Class<?>[0]);
            if (v > 0 && v <= 100) return v;
        } catch (Exception e) { /* unknown */ }
        return -1;
    }

    static String property(String k) {
        try { return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, k); } catch (Exception e) { return ""; }
    }

    static long uptime() {
        try { return (Long) Class.forName("android.os.SystemClock").getMethod("elapsedRealtime").invoke(null); } catch (Exception e) { return System.nanoTime() / 1000000; }
    }
}
