package com.jeelsboobz.sdmaidpro;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "eu.darken.sdmse";

    // SD Maid SE (FOSS) + SD Maid SE Pro (Google Play)
    private static final String[] INFO_CLASSES = new String[]{
            "eu.darken.sdmse.common.upgrade.core.UpgradeRepoFoss$Info",
            "eu.darken.sdmse.common.upgrade.core.UpgradeRepoGplay$Info",
    };

    // field name on unobfuscated builds + obfuscated name in SD Maid SE Pro 2.x
    private static final String[] PRO_FIELDS = new String[]{"isPro", "g"};

    // "Confirming your purchase" = grace period; clear it so purchase reads valid
    private static final String[] GRACE_FIELDS = new String[]{"gracePeriod", "a"};

    // read as fully settled, no billing error
    private static final String[] SETTLED_FIELDS = new String[]{"isSettled", "d"};
    private static final String[] ERROR_FIELDS = new String[]{"error", "c"};

    private static volatile ClassLoader classLoader;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;

        classLoader = lpparam.classLoader;

        for (String className : INFO_CLASSES) {
            try {
                Class<?> infoClass = XposedHelpers.findClass(className, lpparam.classLoader);

                XposedBridge.hookAllConstructors(infoClass, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        forcePro(param.thisObject);
                    }
                });

                XposedBridge.log("[Hook] Hook terpasang pada " + className);
            } catch (Throwable t) {
                XposedBridge.log("[Hook] " + t);
            }
        }
    }

    private static void forcePro(Object info) {
        if (!setBool(info, true, PRO_FIELDS)) {
            XposedBridge.log("[Hook] pro field tidak ditemukan pada " + info.getClass().getName());
        }
        setBool(info, false, GRACE_FIELDS); // sembunyikan "Confirming your purchase"
        setBool(info, true, SETTLED_FIELDS);
        setNull(info, ERROR_FIELDS);
        injectFakePurchase(info); // terbaca pembelian valid (owned), bukan cuma pro
    }

    // Google Play flavor (SD Maid SE Pro): isi ulang purchased/pending seperti pembelian asli
    private static void injectFakePurchase(Object info) {
        ClassLoader cl = classLoader;
        if (cl == null) return;
        if (!info.getClass().getName().endsWith("UpgradeRepoGplay$Info")) return;
        try {
            Class<?> purchaseClass = XposedHelpers.findClass("com.android.billingclient.api.Purchase", cl);
            long now = System.currentTimeMillis();
            String json = "{"
                    + "\"orderId\":\"FAKE-ORDER-0001\","
                    + "\"packageName\":\"" + TARGET_PKG + "\","
                    + "\"productId\":\"eu.darken.sdmse.iap.upgrade.pro\","
                    + "\"productIds\":[\"eu.darken.sdmse.iap.upgrade.pro\"],"
                    + "\"purchaseTime\":" + now + ","
                    + "\"purchaseState\":0,"
                    + "\"purchaseToken\":\"fake-token\","
                    + "\"acknowledged\":true,"
                    + "\"autoRenewing\":false,"
                    + "\"quantity\":1"
                    + "}";
            Object purchase = purchaseClass.getConstructor(String.class, String.class)
                    .newInstance(json, "fake-signature");

            Class<?> z18Class = XposedHelpers.findClass("z18", cl);
            Object sku = XposedHelpers.getStaticObjectField(XposedHelpers.findClass("lz5", cl), "b");

            Class<?> lr6Class = XposedHelpers.findClass("lr6", cl);
            Object ownedEntry = lr6Class.getConstructor(z18Class, purchaseClass).newInstance(sku, purchase);

            List<Object> rawPurchases = new ArrayList<Object>();
            rawPurchases.add(purchase);
            List<Object> owned = new ArrayList<Object>();
            owned.add(ownedEntry);

            Class<?> hs0Class = XposedHelpers.findClass("hs0", cl);
            Object billingData = hs0Class.getConstructor(List.class, List.class)
                    .newInstance(rawPurchases, new ArrayList<Object>());

            XposedHelpers.setObjectField(info, "b", billingData); // billingData
            XposedHelpers.setObjectField(info, "e", owned);       // purchased products
            XposedHelpers.setObjectField(info, "f", new ArrayList<Object>()); // no pending
            XposedHelpers.setObjectField(info, "h", Instant.ofEpochMilli(now)); // last purchase
            setBool(info, true, PRO_FIELDS);
            setBool(info, false, GRACE_FIELDS);
        } catch (Throwable t) {
            XposedBridge.log("[Hook] injectFakePurchase gagal: " + t);
        }
    }

    private static boolean setBool(Object target, boolean value, String[] fields) {
        for (String field : fields) {
            try {
                XposedHelpers.setBooleanField(target, field, value);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static boolean setNull(Object target, String[] fields) {
        for (String field : fields) {
            try {
                XposedHelpers.setObjectField(target, field, null);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }
}
