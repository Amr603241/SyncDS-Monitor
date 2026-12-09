# MASTER AUDIT & FIX PLAN (`SyncDS-Monitor v3.2.0` + `Sync-DS v6.3.1-ds.1`)

## (أ) السبب الجذري لانهيار التحديث التلقائي (`Auto-Updater Crash Root Cause`)

1. **السبب الحرج الأول — انهيار خدمة المقدمة على Android 14+ (`targetSdk = 36`):**
   - في `UpdateDownloadWorker.kt` (السطر `38` و`76`)، يتم استدعاء `setForeground(createForegroundInfo(...))` بنوع `ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC` **خارج كتلة `runCatching`**.
   - ملف `AndroidManifest.xml` يفتقد تماماً إلى:
     * `<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />`
     * `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />`
     * `<service android:name="androidx.work.impl.foreground.SystemForegroundService" android:foregroundServiceType="dataSync" tools:node="merge" />`
   - النتيجة على أجهزة Android 14 / 15 / 16: يرمي النظام `SecurityException` / `MissingForegroundServiceTypeException` غير ملتقط فور الضغط على زر **"تنزيل وتثبيت"**، فينهار التطبيق ويُغلق فوراً.

2. **الخلل الثاني — استهداف فئة `Application` داخل `PackageInstaller.Session`:**
   - في `AppUpdater.kt` (السطر `261`)، استُخدم `Intent(ctx, ctx.javaClass)` داخل `PendingIntent.getActivity(...)` حيث `ctx` هو `@ApplicationContext` (`SyncDsMonitorApp`) وليس `Activity` أو `BroadcastReceiver`، ما يمنع استلام `PackageInstaller.EXTRA_STATUS` (`STATUS_PENDING_USER_ACTION`) لفتح نافذة التثبيت النظامية.

3. **الخلل الثالث — نقص التحصين في `openReleaseInBrowser` و`checkForUpdates`:**
   - `MonitorViewModel.openUpdateInBrowser()` يستدعي `startActivity` دون `runCatching` (احتمال `ActivityNotFoundException`).
   - عدم وجود رسالة خطأ واضحة داخل الواجهة عند فشل `WorkManager` في استكمال التحميل (`lastUpdateErrorFlow`).

---

## (ب) تدقيق باقي أجزاء التطبيق والباكند (`Full App Audit`)

| المكون | الحالة المكتشفة | الإجراء المطلوب |
| :--- | :--- | :--- |
| `AndroidManifest.xml` + `UpdateDownloadWorker` | غياب أذونات وخدمة `foregroundServiceType="dataSync"` + استدعاء `setForeground` خارج `runCatching` | إضافة الأذونات والخدمة وتغليف `setForeground` و`doWork` بالكامل في `runCatching` |
| `AppUpdater.kt` | `PackageInstaller` يستهدف `ctx.javaClass` بدلاً من `ACTION_VIEW` الموثوق via `FileProvider` أو `BroadcastReceiver` | اعتماد `FileProvider` (`ACTION_VIEW`) + `PackageInstaller` عبر `UpdateInstallReceiver` + تغليف `openReleaseInBrowser` بـ `runCatching` |
| `SyncDsMonitorApp.kt` | حفظ `crash_last.txt` بدون إظهاره أو تصفيره بعد القراءة | إضافة قراءة آمنة ومسح للملف بعد العرض |
| `ConnectionResolver.kt` + `InviteCodec.kt` | فصل `TOFU` عن `WAN CA` مكتمل، ومسارات `wanUrls` متوازية، وبوابة فحص الأخطاء واضحة | إضافة اختبار وحدة يغطي معالجة أخطاء التحديث دون استثناء غير ملتقط |
| `syncthing/lib/api/` | `api_remote.go` و`api_tunnel.go` و`api_pairing.go` و`api_command.go` مؤمّنة ومختبرة | التحقق من توافق `SHA256SUMS` وحزم التحديث في `v6.3.1-ds.1` |

---

## (ج) خطة الإصلاح والاختبار خطوة بخطوة

1. **تحديث `AndroidManifest.xml`:**
   - إضافة `FOREGROUND_SERVICE` و`FOREGROUND_SERVICE_DATA_SYNC`.
   - تعريف `<service android:name="androidx.work.impl.foreground.SystemForegroundService" android:foregroundServiceType="dataSync" tools:node="merge" />`.
   - تعريف `<receiver android:name=".core.update.UpdateInstallReceiver" android:exported="false" />` لاستقبال نتيجة `PackageInstaller.Session` وتشغيل نافذة التثبيت عند `STATUS_PENDING_USER_ACTION`.
2. **تحصين `UpdateDownloadWorker.kt` و`AppUpdater.kt` و`MonitorViewModel.kt`:**
   - تغليف `setForeground(...)` في `UpdateDownloadWorker` بـ `runCatching` حتى لو منع النظام إشعار المقدمة (Android 13+ بدون إذن إشعارات أو قيود البطارية)، يستمر التنزيل في الخلفية بدون انهيار.
   - إضافة `lastErrorFlow` في `AppUpdater` وإظهارها للمستخدم عبر `Snackbar` مع زر **"صفحة الإصدار"**.
   - استبدال `ctx.javaClass` في `installViaPackageSession` بـ `UpdateInstallReceiver` (`PendingIntent.getBroadcast`).
   - تغليف `openReleaseInBrowser` بـ `runCatching`.
3. **الاختبار والبناء والنشر:**
   - كتابة اختبار وحدة للتحقق من عدم رمي `AppUpdater` لأي استثناء غير معالج عند غياب `Context` أو فشل الشبكة.
   - تحديث `versionCode = 22` و`versionName = "3.2.0"` في `app/build.gradle.kts`.
   - تشغيل `go test -count=1 ./lib/api/...` في `syncthing` و`.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` في `SyncDS-Monitor`.
   - دفع التعديلات ونشر **`v3.2.0`** مرفقاً بـ **`Sync-DS-Monitor-v3.2.0.apk`** على GitHub.
