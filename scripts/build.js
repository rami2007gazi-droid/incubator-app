// يبني الـ APK كاملاً: node scripts/build.js
const fs = require("fs"), path = require("path"), { execSync } = require("child_process");
const run = (c, cwd) => execSync(c, { stdio: "inherit", cwd });

if (!fs.existsSync("android")) run("npx cap add android");

const mf = path.join("android", "app", "src", "main", "AndroidManifest.xml");
let m = fs.readFileSync(mf, "utf8");
if (!m.includes("POST_NOTIFICATIONS")) {
  const perms = [
    "POST_NOTIFICATIONS", "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM",
    "VIBRATE", "RECEIVE_BOOT_COMPLETED", "WAKE_LOCK"
  ].map(p => `    <uses-permission android:name="android.permission.${p}" />`).join("\n");
  m = m.replace("</manifest>", perms + "\n</manifest>");
  fs.writeFileSync(mf, m);
}

// خدمة تشغيل الصوت المتكرر: صلاحياتها وتسجيلها في المانيفست
if (!m.includes("FOREGROUND_SERVICE_MEDIA_PLAYBACK")) {
  const perms2 = ["FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK"]
    .map(p => `    <uses-permission android:name="android.permission.${p}" />`).join("\n");
  m = m.replace("</manifest>", perms2 + "\n</manifest>");
  m = m.replace("</application>", '    <service android:name=".AlarmService" android:exported="false" android:foregroundServiceType="mediaPlayback" />\n    </application>');
  fs.writeFileSync(mf, m);
}

// صلاحية البصمة
if (!m.includes("USE_BIOMETRIC")) {
  const perms3 = ["USE_BIOMETRIC", "USE_FINGERPRINT"]
    .map(p => `    <uses-permission android:name="android.permission.${p}" />`).join("\n");
  m = m.replace("</manifest>", perms3 + "\n</manifest>");
  fs.writeFileSync(mf, m);
}

// نغمة الإشعار: ضع أي ملف باسم ringtone.wav أو ringtone.mp3 أو ringtone.ogg داخل مجلد resources
const rf = fs.readdirSync("resources").find(f => /^ringtone\.(wav|mp3|ogg)$/i.test(f));
if (rf) {
  const raw = path.join("android", "app", "src", "main", "res", "raw");
  fs.mkdirSync(raw, { recursive: true });
  fs.copyFileSync(path.join("resources", rf), path.join(raw, rf.toLowerCase()));
  const hf = path.join("www", "index.html");
  fs.writeFileSync(hf, fs.readFileSync(hf, "utf8").replace(/sound:"ringtone\.[a-z0-9]+"/, `sound:"${rf.toLowerCase()}"`));
}

// أيقونة التطبيق: تُنسخ من resources/icons فوق أيقونات أندرويد الافتراضية
const iconsDir = path.join("resources", "icons");
if (fs.existsSync(iconsDir)) {
  const resDir = path.join("android", "app", "src", "main", "res");
  const copyTree = (src, dst) => {
    fs.mkdirSync(dst, { recursive: true });
    for (const e of fs.readdirSync(src, { withFileTypes: true })) {
      const s = path.join(src, e.name), d = path.join(dst, e.name);
      e.isDirectory() ? copyTree(s, d) : fs.copyFileSync(s, d);
    }
  };
  copyTree(iconsDir, resDir);
}

// عند وصول إشعار فيه علامة التكرار: شغّل خدمة الصوت (AlarmService)
{
  const tp = path.join("node_modules", "@capacitor", "local-notifications", "android", "src", "main", "java", "com", "capacitorjs", "plugins", "localnotifications", "TimedNotificationPublisher.java");
  let src = fs.readFileSync(tp, "utf8");
  const needle = "notificationManager.notify(id, notification);";
  if (!src.includes(needle)) throw new Error("تعذّر تعديل TimedNotificationPublisher: تغيّر الكود في هذه النسخة");
  if (!src.includes("AlarmService")) {
    src = src.replace(needle, needle + `
        if ((notification.flags & Notification.FLAG_INSISTENT) != 0) {
            try {
                Intent ringIntent = new Intent();
                ringIntent.setClassName(context.getPackageName(), context.getPackageName() + ".AlarmService");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(ringIntent);
                } else {
                    context.startService(ringIntent);
                }
            } catch (Exception e) {
                Logger.error(Logger.tags("LN"), "ring start failed", e);
            }
        }`);
    fs.writeFileSync(tp, src);
  }
}

// تكرار صوت إشعار التقليب حتى يُلغى الإشعار (FLAG_INSISTENT) عند وجود extra.loop
{
  const lnm = path.join("node_modules", "@capacitor", "local-notifications", "android", "src", "main", "java", "com", "capacitorjs", "plugins", "localnotifications", "LocalNotificationManager.java");
  let src = fs.readFileSync(lnm, "utf8");
  const needle = "Notification buildNotification = mBuilder.build();";
  if (!src.includes(needle)) throw new Error("تعذّر تعديل LocalNotificationManager: تغيّر الكود في هذه النسخة");
  if (!src.includes("FLAG_INSISTENT")) {
    src = src.replace(needle, needle + `
        if (localNotification.getExtra() != null && localNotification.getExtra().optBoolean("loop", false)) {
            buildNotification.flags |= Notification.FLAG_INSISTENT;
        }`);
    fs.writeFileSync(lnm, src);
  }
}

// إضافة أندرويد لاختيار نغمة من الهاتف (native/RingtonePickerPlugin.java)
{
  const walk = d => fs.readdirSync(d, { withFileTypes: true }).flatMap(e => e.isDirectory() ? walk(path.join(d, e.name)) : [path.join(d, e.name)]);
  const main = walk(path.join("android", "app", "src", "main", "java")).find(f => f.endsWith("MainActivity.java"));
  if (!main) throw new Error("MainActivity.java غير موجود");
  const pkg = /package\s+([\w.]+);/.exec(fs.readFileSync(main, "utf8"))[1];
  const plugin = fs.readFileSync(path.join("native", "RingtonePickerPlugin.java"), "utf8").replace(/__PKG__/g, pkg);
  fs.writeFileSync(path.join(path.dirname(main), "RingtonePickerPlugin.java"), plugin);
  fs.writeFileSync(path.join(path.dirname(main), "AlarmService.java"), fs.readFileSync(path.join("native", "AlarmService.java"), "utf8").replace(/__PKG__/g, pkg));
  fs.writeFileSync(path.join(path.dirname(main), "BiometricPlugin.java"), fs.readFileSync(path.join("native", "BiometricPlugin.java"), "utf8").replace(/__PKG__/g, pkg));
  fs.writeFileSync(path.join(path.dirname(main), "BackupPlugin.java"), fs.readFileSync(path.join("native", "BackupPlugin.java"), "utf8").replace(/__PKG__/g, pkg));
  fs.writeFileSync(main, `package ${pkg};

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(RingtonePickerPlugin.class);
        registerPlugin(BackupPlugin.class);
        registerPlugin(BiometricPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
`);
}

run("npx cap sync android");

const win = process.platform === "win32";
if (!win) run("chmod +x gradlew", "android");
run(win ? "gradlew.bat assembleDebug" : "./gradlew assembleDebug", "android");

const out = path.join("android", "app", "build", "outputs", "apk", "debug", "app-debug.apk");
console.log("\n✅ الـ APK جاهز هنا:\n" + path.resolve(out));
