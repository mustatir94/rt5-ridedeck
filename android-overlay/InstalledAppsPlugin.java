package com.ridedeck.rt5;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Base64;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@CapacitorPlugin(name = "InstalledApps")
public class InstalledAppsPlugin extends Plugin {

    @PluginMethod
    public void getApps(PluginCall call) {
        final boolean includeIcons = call.getBoolean("includeIcons", true);
        final boolean includeSystem = call.getBoolean("includeSystem", true);

        new Thread(() -> {
            try {
                Context context = getContext();
                if (context == null) {
                    call.reject("Context Android tidak tersedia");
                    return;
                }

                PackageManager pm = context.getPackageManager();
                Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
                mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

                List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
                Set<String> seen = new HashSet<>();
                List<JSObject> appList = new ArrayList<>();
                String selfPackage = context.getPackageName();

                for (ResolveInfo info : resolveInfos) {
                    if (info.activityInfo == null || info.activityInfo.applicationInfo == null) continue;
                    String pkg = info.activityInfo.packageName;
                    if (pkg == null || pkg.equals(selfPackage) || seen.contains(pkg)) continue;
                    seen.add(pkg);

                    ApplicationInfo appInfo = info.activityInfo.applicationInfo;
                    boolean isSystem = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    if (!includeSystem && isSystem) continue;

                    CharSequence labelCs = info.loadLabel(pm);
                    String label = (labelCs != null) ? labelCs.toString() : pkg;

                    JSObject item = new JSObject();
                    item.put("packageName", pkg);
                    item.put("name", label);
                    item.put("isSystem", isSystem);

                    if (includeIcons) {
                        try {
                            Drawable icon = info.loadIcon(pm);
                            String base64 = drawableToBase64(icon, 96);
                            item.put("icon", base64 != null ? "data:image/png;base64," + base64 : "");
                        } catch (Exception ignored) {
                            item.put("icon", "");
                        }
                    }

                    appList.add(item);
                }

                appList.sort(Comparator.comparing(a -> a.optString("name", "").toLowerCase()));

                JSArray resultArr = new JSArray();
                for (JSObject obj : appList) {
                    resultArr.put(obj);
                }

                JSObject ret = new JSObject();
                ret.put("apps", resultArr);
                ret.put("count", appList.size());
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("Gagal membaca senarai aplikasi: " + e.getMessage());
            }
        }).start();
    }

    @PluginMethod
    public void launchApp(PluginCall call) {
        String pkg = call.getString("packageName");
        if (pkg == null || pkg.trim().isEmpty()) {
            call.reject("packageName diperlukan");
            return;
        }
        try {
            Context context = getContext();
            if (context == null) {
                call.reject("Context Android tidak tersedia");
                return;
            }
            PackageManager pm = context.getPackageManager();
            Intent launchIntent = pm.getLaunchIntentForPackage(pkg);
            if (launchIntent == null) {
                call.reject("Aplikasi tidak dapat dibuka: " + pkg);
                return;
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(launchIntent);

            JSObject ret = new JSObject();
            ret.put("launched", true);
            ret.put("packageName", pkg);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Ralat semasa membuka aplikasi: " + e.getMessage());
        }
    }

    private String drawableToBase64(Drawable drawable, int sizePx) {
        if (drawable == null) return null;
        Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, sizePx, sizePx);
        drawable.draw(canvas);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 85, baos);
        bitmap.recycle();
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
    }
}
