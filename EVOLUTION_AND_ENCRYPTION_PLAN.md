# خطة التطوير الشاملة والتشفير المتقدم (`EVOLUTION_AND_ENCRYPTION_PLAN.md`)

> **نطاق الخطة:** ترقية معمارية وأمنية ووظيفية متكاملة عبر مستودعي **Sync DS** (`C:\Users\amr60\Videos\سينك\syncthing`) و**Sync DS Monitor** (`C:\Users\amr60\Videos\سينك\SyncDS-Monitor`) استناداً إلى التدقيق الفعلي للكود القائم.

---

## ملخص التدقيق المعماري للوضع الراهن (`Deep Codebase Audit`)

### أ. مستودع الويندوز (`syncthing`)
1. **البنية التشفيرية القائمة:** يمتلك المحرك الأساسي دعماً أصلياً متقدماً في `lib/protocol/encryption.go` (`XChaCha20-Poly1305` للكتل وبيانات `FileInfo`، و`AES-SIV` عبر `miscreant` لتشفير أسماء الملفات وتجزئة الكتل، و`scrypt` `N=32768, r=8, p=1` + `HKDF-SHA256` لاشتقاق المفاتيح، و`FolderTypeReceiveEncrypted` في `lib/config/foldertype.go` و`lib/model/folder_recvenc.go`). كما توجد خاصية `SensitiveVault` في `lib/config/folderconfiguration.go` وبوابة PIN مؤقتة (`X-SyncDS-Vault-Token`) في `lib/api/api_vault_lock.go`.
2. **الفجوات والديون التقنية المكتشفة:**
   - **غياب مسارات التشفير في Sync DS API:** لا توجد نقاط نهاية مخصصة لإدارة كلمات مرور التشفير (`EncryptionPassword`) أو فحص بصمة التشفير (`PasswordToken`) أو قفل/فتح المجلدات عن بُعد من الهاتف.
   - **الاقتران والروابط المؤقتة غير مشفرة طرفياً:** `api_pairing.go` يضع `apiKey` و`STINV1:` بصيغة نصية/Base64 داخل الاستجابة، و`api_share_links.go` يخزّن الروابط في الذاكرة فقط (`globalShareLinks` يضيع عند إعادة التشغيل) مع تجزئة SHA-256 أحادية لكلمة المرور وملفات غير مشفرة على القرص.
   - **نقص واجهات الويب لميزات Sync DS:** مسارات `/rest/syncds/tunnel/*` و`/rest/syncds/share/link` و`/rest/syncds/security/shield*` و`/rest/syncds/remote/*` غير مربوطة في `gui/default/syncthing/syncds/`.
   - **ديون تقنية متفرقة:** استخدام `context.TODO()` في `lib/api/api.go:1475`، وبقاء `vaultTokenManager` في الذاكرة فقط، ووضع `// FIXME` في `lib/api/api.go:71`.

### ب. مستودع الأندرويد (`SyncDS-Monitor`)
1. **ثغرات الأمان والتخزين:**
   - `VaultStorage.kt` يستخدم مفتاح طوارئ حتمياً (`SHA-256(packageName + "#v2-persistent-vault")`) في `syncds_vault_v2_fallback` يمكن فك تشفيره دون معرفة المستخدم في حال الوصول لملفات التطبيق.
   - `ConnectionResolver.kt` يعطل `HostnameVerifier` بالكامل متى ما وُجدت بصمة `effectivePin`، ولا يثبّت الشهادات الذاتية على مسارات `WAN`، كما أن تصنيف الشبكات المحلية (`10.*` و`172.*`) غير متماثل بين `InviteCodec.isLanUrl()` و`ConnectionResolver.buildService()`.
   - `MonitorRepository.callPairWithTofuFallback()` يقبل بصمة الشهادة غير الموثوقة تلقائياً أثناء الاقتران بـ 6 أرقام دون تأكيد المستخدم.
   - `AppUpdater.kt` يتحقق من ترويسة ZIP و`getPackageArchiveInfo` فقط دون التحقق من توقيع المطور أو تجزئة `SHA-256`.
   - `app/build.gradle.kts` يحتوي على كلمات مرور توقيع مكتوبة نصياً في `signingConfigs.create("shared")` وتعطيل `isMinifyEnabled` في نسخة `release`.
2. **أعطال ومشاكل الكفاءة:**
   - **استنزاف البطارية والاتصال:** `ConnectionResolver.buildService()` ينشئ `OkHttpClient` و`SSLContext` و`TrustManagerFactory` و`Retrofit` جديداً **لكل طلب API منفرد** (أكثر من 7 مجمّعات اتصال في كل تحديث للوحة القيادة!).
   - **`MobileBackupWorker.kt` معطّل على Android 11+:** يعتمد على `Environment.getExternalStorageDirectory()` دون SAF/`MediaStore` ودون أذونات وسائط، و`take(50)` بدون فرز يعيق نسخ الملفات الجديدة.
   - **`LanMdnsScanner.kt`:** يستخدم `NsdManager.resolveService` المهجور مع `delay(850)` ثابت، ويفحص `/24` بالكامل في `ConnectViewModel.init`.
   - **مخاطر الملفات والترحيل:** `MonitorRepository.downloadRemoteFile` يختزل المسار إلى اسم الملف فقط مما يسبب استبدال ملفات متشابهة الأسماء في مجلدات مختلفة، و`MonitorDatabase.kt` يبتلع أخطاء `ALTER TABLE` عبر `runCatching`.
3. **مشاكل الواجهة وتجربة المستخدم:**
   - قراءة الحافظة تلقائياً عند فتح `ConnectScreen.kt` (تُظهر إشعار النظام "تم اللصق من الحافظة")، وغياب طلب إذن `POST_NOTIFICATIONS` في التشغيل الأول.
   - اقتصار اختيار مجلد النسخ الاحتياطي في `FoldersScreen.kt` على `folders.take(3)`، وازدحام 4 أزرار أيقونية (`192dp`) في صف واحد داخل متصفح الملفات، وغياب الحالة الفارغة.
   - تكدس 4 أزرار بنصوص عربية في صف واحد بـ `SettingsScreen.kt` مما يؤدي لقصّ النصوص، وغياب تأكيد الحذف، واكتفاء `RemoteControlScreen.kt` بابتلاع الأخطاء دون رسالة للمستخدم.

---

## المحور الأول: ميزة التشفير المتقدم الشامل (`255a / X25519 + ChaCha20-Poly1305 / AES-256-GCM`)

### 1.1 تشفير المجلدات غير الموثوقة (`Encrypted Untrusted Folders`)
- **الهدف:** تمكين المستخدم من إنشاء وربط وإدارة مجلدات مشفرة بالكامل (`ReceiveEncrypted`) من الويندوز والأندرويد، بحيث لا يرى الجهاز البعيد سوى كتل وأسماء مشفرة ولا تُفك إلا بالمفتاح الصحيح.
- **الملفات المستهدفة:**
  - الويندوز: `lib/api/api_encryption.go` (جديد)، `lib/api/syncds_routes.go`، `lib/model/model.go`، `lib/config/folderconfiguration.go`، `gui/default/syncthing/folder/editFolderModalView.html`.
  - الأندرويد: `data/remote/SyncDsApiService.kt`، `data/remote/SyncDsDtos.kt`، `data/repository/MonitorRepository.kt`، `ui/screens/folders/FoldersScreen.kt`، `ui/screens/devices/DevicesScreen.kt`.
- **آلية التنفيذ التقنية:**
  1. الاستفادة من محرك التشفير الأصلي في `lib/protocol/encryption.go` (`XChaCha20-Poly1305` + `AES-SIV` + `scrypt`) وإضافة نقطة نهاية `GET /rest/syncds/folders/encryption` التي تُرجع لكل مجلد: نوع المجلد، الأجهزة المرتبطة بصيغة مشفرة، حالة التحقق من `folderEncryptionPasswordTokens` في `lib/model/model.go`، ومؤشر `sensitiveVault`.
  2. إضافة `POST /rest/syncds/folders/encryption` (محمي بـ `X-API-Key` + `requireVaultUnlock`) لضبط أو تدوير `EncryptionPassword` لجهاز محدد داخل `FolderDeviceConfiguration` وتفعيل وضع `Untrusted` على الجهاز البعيد مع التحقق من قوة المفتاح (الحد الأدنى للإنتروبيا).
  3. في الأندرويد: عرض شارة **"مشفر E2EE"** داخل `FoldersScreen.kt` و`DevicesScreen.kt` مع نافذة لإدخال/توليد كلمة مرور التشفير القوية (باستخدام `SecureRandom` على الجهاز) ومقارنة بصمة `PasswordToken` بين الأجهزة دون إرسال كلمة المرور كنص مكشوف في السجلات.
- **معيار التحقق والاختبار:**
  - اختبارات Go في `lib/api/api_encryption_test.go` تثبت رفض كلمات المرور الضعيفة، وتطابق `PasswordToken` مع `lib/protocol/encryption.go`، وحجب التعديل بدون `X-API-Key`.
  - اختبارات وحدة في الأندرويد للتحقق من توليد المفتاح وتشفير DTOs وعدم طباعتها في `Logcat`.

### 1.2 تشفير النقل والحزم وتبادل المفاتيح (`Encrypted Tunnel & X25519 Payload`)
- **الهدف:** تأمين تبادل مفاتيح الاقتران (`apiKey` وبيانات الخادم) عبر تبادل مفاتيح `X25519`، وتشفير الملفات المرفوعة والمشارَكة مؤقتاً بحيث لا تُكشف محتوياتها على القرص أو الشبكة.
- **الملفات المستهدفة:**
  - الويندوز: `lib/api/api_pairing.go`، `lib/api/api_share_links.go`، `lib/api/syncds_routes.go`.
  - الأندرويد: `core/network/InviteCodec.kt`، `core/network/ConnectionResolver.kt`، `core/security/VaultStorage.kt`، `data/repository/MonitorRepository.kt`.
- **آلية التنفيذ التقنية:**
  1. **بروتوكول الدعوة المشفر (`STINV2:`):** في `api_pairing.go` و`InviteCodec.kt`، يولّد الهاتف زوج مفاتيح مؤقت `X25519` (`crypto/ecdh` في Go و`KeyPairGenerator("X25519")` / `BouncyCastle/Conscrypt` أو `Tink` في أندرويد)؛ عند الاقتران بـ 6 أرقام أو `STINV2:` يُشتق مفتاح جلسة مشترك عبر `HKDF-SHA256` وتُشفّر حزمة `apiKey` + `encryptionKeys` بـ `ChaCha20-Poly1305` مع الإبقاء على قراءة `STINV1:` للتوافق الرجعي مؤقتاً.
  2. **تشفير المشاركات المؤقتة (`E2EE Share Links`):** ترقية `api_share_links.go` لاستخدام `Argon2id` (أو `scrypt`) بدلاً من SHA-256 أحادي الجولة لكلمة المرور، وتوفير خيار `encryptAtRest: true` الذي يغلف الملف المؤقت بـ `AES-256-GCM` / `XChaCha20-Poly1305` ولا يفكه إلا عند تقديم كلمة المرور الصحيحة في `GET /rest/noauth/share/{token}`، مع حفظ فهرس الروابط في ملف JSON مهيأ بـ `0600` بدلاً من الذاكرة فقط.
- **معيار التحقق والاختبار:**
  - اختبار تبادل `X25519` + فك تغليف `STINV2:` بين Go وأندرويد (مع اختبار فشل فك التشفير عند العبث بأي بايت من التاج `Poly1305`).
  - اختبار `api_share_links_test.go` للتحقق من بقاء الروابط بعد إعادة تشغيل المدير ومن فشل فك التشفير بكلمة مرور خاطئة.

### 1.3 إدارة المفاتيح والنسخ الاحتياطي الآمن (`Key Vault & Recovery Key`)
- **الهدف:** إزالة الاعتماد على المفتاح الحتمي في `VaultStorage.kt`، وتمكين المستخدم من تصدير/استيراد **مفتاح استرداد رئيسي (`Recovery Key`)** وقفل/فتح المجلدات الحساسة عن بُعد.
- **الملفات المستهدفة:**
  - الويندوز: `lib/api/api_vault_lock.go`، `lib/api/syncds_routes.go`، `gui/default/syncthing/syncds/securityLockService.js`.
  - الأندرويد: `core/security/VaultStorage.kt`، `ui/screens/settings/SettingsScreen.kt`، `ui/screens/dashboard/DashboardScreen.kt`.
- **آلية التنفيذ التقنية:**
  1. في `VaultStorage.kt`: استبدال المفتاح المشتق من `packageName` بمفتاح مشتق من كلمة مرور رئيسية أو رمز استرداد عشوائي (256-bit مقروء بصيغة Base32 مقسّمة) عبر `PBKDF2WithHmacSHA256` / `Argon2id` مع ملح عشوائي محفوظ، واستخدامه لنسخ الخوادم ومفاتيح API احتياطياً بشكل آمن عبر التحديثات.
  2. في `api_vault_lock.go`: حفظ رموز الخزنة الصالحة مع ربطها ببصمة الجهاز الطالب، وتوفير نقطة `POST /rest/syncds/vault/lock` لإلغاء الجلسة النشطة فوراً من الهاتف أو الويندوز، مع ربط `SensitiveVault` ببطاقة الأمان في `DashboardScreen.kt`.
- **معيار التحقق والاختبار:**
  - اختبار `VaultStorageTest.kt` يثبت أن ملف الطوارئ لا يمكن فكه بدون مفتاح الاسترداد، وأن استيراد مفتاح الاسترداد يستعيد جميع الخوادم المحفوظة.

---

## المحور الثاني: إصلاح الأعطال المتبقية وتحصين الاستقرار (`Stability & Zero-Crash`)

### 2.1 تحصين التحديث التلقائي (`AppUpdater` Hardening)
- **الهدف:** ضمان أمان وسلاسة التحديث التلقائي ومنع تثبيت أي ملف تالف أو غير موقّع، ومنع اختناق الإشعارات أثناء التحميل.
- **الملفات المستهدفة:**
  - الأندرويد: `core/update/AppUpdater.kt`، `core/update/UpdateDownloadWorker.kt`، `core/update/UpdateInstallReceiver.kt`، `AndroidManifest.xml`.
- **آلية التنفيذ التقنية:**
  1. التحقق من مطابقة بصمة شهادة توقيع الـ APK المنزّل (`SigningInfo` عبر `PackageManager.GET_SIGNING_CERTIFICATES`) مع شهادة التطبيق المثبت حالياً (أو بصمة SHA-256 المنشورة في الإصدار) قبل إطلاق نافذة التثبيت.
  2. تقليل وتيرة تحديث إشعار `setForegroundAsync` في `UpdateDownloadWorker.kt` إلى كل `250ms` أو كل تغيّر بنسبة `2%` بدلاً من استدعائه مع كل 16KB.
  3. استبدال `PendingIntent.FLAG_MUTABLE` في `installViaPackageSession` بآلية `FLAG_MUTABLE` محصورة على `Intent` صريح لـ `UpdateInstallReceiver` مع التحقق من الصلاحية، وإضافة طلب إذن `POST_NOTIFICATIONS` في Android 13+.
- **معيار التحقق والاختبار:**
  - اختبار وحدة في `AppUpdaterTest.kt` يرفض ملف APK ببصمة شهادة مختلفة، ويؤكد عدم استدعاء تحديث التقدم بشكل مفرط.

### 2.2 إصلاح النسخ الاحتياطي التلقائي على Android 11–16 (`MobileBackupWorker`)
- **الهدف:** جعل النسخ الاحتياطي من الهاتف إلى الحاسوب يعمل فعلياً وفق قيود التخزين المحدّث (`Scoped Storage`) دون فقدان الملفات الجديدة.
- **الملفات المستهدفة:**
  - الأندرويد: `core/worker/MobileBackupWorker.kt`، `ui/screens/folders/FoldersScreen.kt`، `data/local/MonitorDatabase.kt`، `AndroidManifest.xml`.
- **آلية التنفيذ التقنية:**
  1. استبدال `Environment.getExternalStorageDirectory()` باختيار مجلد صريح عبر `ActivityResultContracts.OpenDocumentTree` وحفظ `takePersistableUriPermission`، ثم القراءة عبر `DocumentFile.fromTreeUri(...)` (أو `MediaStore` للصور مع طلب `READ_MEDIA_IMAGES` عند اختيار الكاميرا).
  2. حفظ طابع آخر ملف مرفوع (`lastSyncedModifiedMs`) في `Room` وترتيب الملفات زمنياً قبل الرفع (بدلاً من `take(50)` العشوائي)، وإضافة قيد `setRequiresBatteryNotLow(true)`.
- **معيار التحقق والاختبار:**
  - اختبار `MobileBackupWorkerTest.kt` يتحقق من فرز الملفات حسب الأحدث وتجاوز الملفات المرفوعة سابقاً.

### 2.3 منع أخطاء الملفات وقواعد البيانات و`crash_last.txt`
- **الهدف:** إنهاء أخطاء استبدال الملفات المتشابهة الأسماء، وكشف أخطاء الترحيل بدلاً من ابتلاعها، وعرض آخر انهيار مسجّل للمستخدم.
- **الملفات المستهدفة:**
  - الأندرويد: `data/repository/MonitorRepository.kt`، `data/local/MonitorDatabase.kt`، `SyncDsMonitorApp.kt`، `ui/screens/MonitorViewModel.kt`.
  - الويندوز: `lib/api/api.go`.
- **آلية التنفيذ التقنية:**
  1. في `MonitorRepository.downloadRemoteFile`: الحفاظ على البنية النسبية للمسار داخل `cacheDir/downloads/<folderId>/<relativePath>` مع التحقق الصارم بـ `canonicalPath + File.separator`، واستخدام `File.createTempFile` في `uploadFromUri` لمنع تضارب الرفع المتزامن.
  2. في `MonitorDatabase.kt`: إزالة `runCatching` التي تبتلع أخطاء `ALTER TABLE` في الترحيلات وإضافة `MIGRATION_4_5` النظيف مع اختبار `MigrationTestHelper`.
  3. في `SyncDsMonitorApp.kt` و`MonitorViewModel.kt`: قراءة `crash_last.txt` عند الإقلاع لعرض بطاقة تشخيص قابلة للنسخ/المسح بدلاً من تجاهل الملف.
  4. في `syncthing/lib/api/api.go:1475`: تمرير سياق الطلب الفعلي بدلاً من `context.TODO()` في `ReportDataPreview`.
- **معيار التحقق والاختبار:**
  - اختبار `MonitorRepositoryTest.kt` لتنزيل ملفين بنفس الاسم من مجلدين فرعيين مختلفين دون استبدال، واختبار ترحيل Room من v4 إلى v5.

---

## المحور الثالث: تحسين الاتصال الذكي والأداء (`Next-Gen Connectivity`)

### 3.1 توحيد مجمّع `OkHttpClient` وإعادة استخدام الاتصالات (`Connection Pooling`)
- **الهدف:** خفض زمن الاستجابة واستهلاك البطارية والذاكرة عبر إلغاء إنشاء `OkHttpClient` جديد لكل طلب.
- **الملفات المستهدفة:**
  - الأندرويد: `core/network/ConnectionResolver.kt`، `di/AppModule.kt`.
- **آلية التنفيذ التقنية:**
  1. إنشاء `OkHttpClient` أساسي واحد محقون عبر Hilt بمجمّع اتصالات مشترك (`ConnectionPool(8, 5, TimeUnit.MINUTES)`) و`Dispatcher` موحد.
  2. استخدام `baseClient.newBuilder()` مع كاش خفيف (`ConcurrentHashMap<String, OkHttpClient>`) لمثيلات `SSLContext` + `Retrofit` مفهرسة ببصمة الشهادة (`tlsCertSha256`) فقط، بحيث تتشارك جميع الطلبات في نفس الـ `ConnectionPool` وخيوط الشبكة.
- **معيار التحقق والاختبار:**
  - اختبار وحدة يؤكد أن طلبين متتاليين لنفس الخادم يعيدان استخدام نفس مثيل `OkHttpClient`/`Retrofit` ويشتركان في `ConnectionPool` واحد.

### 3.2 إحكام تثبيت الشهادات وتصنيف الشبكات (`Strict TLS Pinning & RFC-1918`)
- **الهدف:** سد ثغرات `HostnameVerifier` وتصنيف عناوين `10.x` و`172.16-31.x`، ودعم التثبيت الذاتي لشبكات `WAN/Overlay` دون قبول صامت للشهادات المجهولة.
- **الملفات المستهدفة:**
  - الأندرويد: `core/network/ConnectionResolver.kt`، `core/network/InviteCodec.kt`، `data/repository/MonitorRepository.kt`.
- **آلية التنفيذ التقنية:**
  1. إصلاح `InviteCodec.isLanUrl()` لفحص نطاقات `RFC-1918` بدقة (`10.0.0.0/8`، `172.16.0.0/12`، `192.168.0.0/16`، `.local`) وإزالة الاستثناء المؤقت لـ `10.` في `ConnectionResolver.buildService()`.
  2. السماح بتطبيق `TofuTrustManager` على مسارات `WAN/Overlay` أيضاً متى ما توفرت بصمة `tlsCertSha256` صريحة في ملف الخادم، وتقييد `HostnameVerifier` ليتحقق من تطابق الشهادة المثبتة بدقة (وليس تجاوزاً أعمى عند أي نص غير فارغ).
  3. في `MonitorRepository.callPairWithTofuFallback()`: استبدال القبول الصامت للشهادة غير الموثوقة في الاقتران اليدوي بمطالبة المستخدم بتأكيد بصمة الشهادة (`Fingerprint Confirmation Dialog`) أو مطابقتها مع `STINV2`.
- **معيار التحقق والاختبار:**
  - اختبارات وحدة في `InviteCodecTest.kt` و`ConnectionResolverTest.kt` تغطي `10.0.0.5` و`172.16.0.1` و`172.32.0.1` (عام) ورفض الشهادة عند اختلاف البصمة.

### 3.3 تسريع الاكتشاف المحلي وتخفيف استهلاك البطارية (`NSD + Debounce + Widget Summary`)
- **الهدف:** إزالة المسح العشوائي الثقيل لـ 254 عنواناً عند كل فتح للشاشة، وتقليل طلبات الخلفية للودجت وتبديل الشبكة.
- **الملفات المستهدفة:**
  - الأندرويد: `core/network/LanMdnsScanner.kt`، `ui/screens/connect/ConnectViewModel.kt`، `ui/screens/MonitorViewModel.kt`، `ui/widget/SyncDsWidget.kt`.
  - الويندوز: `lib/api/api_remote.go` (أو `syncds_routes.go`).
- **آلية التنفيذ التقنية:**
  1. في `LanMdnsScanner.kt`: الاعتماد أولاً على `NsdManager` (مع دعم `ServiceInfoCallback` لـ API 34+ وطابور تسلسلي لتفادي `FAILURE_ALREADY_ACTIVE` وإنهاء فوري عند أول استجابة بدل `delay(850)` الثابت)، وقصر فحص المنفذ `8384` على طلب المستخدم الصريح أو على بوابة الشبكة والعناوين المخزنة مسبقاً.
  2. في `MonitorViewModel.kt`: إضافة `debounce(400)` لمراقب تغيّر الشبكة (`ConnectivityManager.NetworkCallback`).
  3. إضافة نقطة خفيفة `GET /rest/syncds/widget/summary` في الويندوز تُرجع حالة الصحة وعدد الأجهزة والسرعة في طلب واحد يستهلكه `SyncDsWidget.kt` بدلاً من استدعاء `fetchDashboard()` الكامل.
- **معيار التحقق والاختبار:**
  - اختبار قياس زمن استدعاء الودجت بطلب HTTP واحد عبر `MockWebServer` واختبار Go لنقطة `/rest/syncds/widget/summary`.

---

## المحور الرابع: الميزات الجديدة للإنتاجية والتحكم عن بُعد (`New Features`)

### 4.1 مزامنة الحافظة المشفرة بين الهاتف والويندوز (`E2EE Clipboard Sync`)
- **الهدف:** إرسال واستقبال النصوص/الروابط الحساسة بين الحاسوب والهاتف مشفرة من الطرف إلى الطرف مع انتهاء صلاحية تلقائي.
- **الملفات المستهدفة:**
  - الويندوز: `lib/api/api_clipboard.go` (جديد)، `lib/api/syncds_routes.go`، `gui/default/syncthing/syncds/`.
  - الأندرويد: `data/remote/SyncDsApiService.kt`، `data/repository/MonitorRepository.kt`، `ui/screens/dashboard/DashboardScreen.kt`، `ui/screens/remote/RemoteControlScreen.kt`.
- **آلية التنفيذ التقنية:**
  1. نقاط نهاية `POST /rest/syncds/clipboard` و`GET /rest/syncds/clipboard` تحفظ الحزمة المشفرة (`ChaCha20-Poly1305`) في الذاكرة فقط بمهلة انتهاء تلقائية (`TTL = 5m`) دون كتابتها على القرص أو السجلات.
  2. في الأندرويد: زر **"إرسال الحافظة للحاسوب"** و**"جلب من الحاسوب"** مع تمييز النسخ بـ `ClipDescription.EXTRA_IS_SENSITIVE` على Android 13+.
- **معيار التحقق والاختبار:**
  - اختبار Go للتحقق من انتهاء `TTL` ومن أن النص المخزن في الذاكرة لا يظهر كنص واضح بدون مفتاح الجلسة.

### 4.2 جدولة المزامنة الذكية والتحكم المتقدم بالعمليات (`Smart Sync Scheduler & Service Controls`)
- **الهدف:** أتمتة إيقاف/استئناف المزامنة حسب ساعات العمل أو حالة النفق، وتوسيع مراقبة العمليات الحية.
- **الملفات المستهدفة:**
  - الويندوز: `lib/api/api_scheduler.go` (جديد)، `lib/api/api_remote.go`، `lib/api/syncds_routes.go`.
  - الأندرويد: `data/remote/SyncDsApiService.kt`، `ui/screens/folders/FoldersScreen.kt`، `ui/screens/remote/RemoteControlScreen.kt`.
- **آلية التنفيذ التقنية:**
  1. محرك جدولة خفيف في الويندوز (`GET/POST /rest/syncds/scheduler`) يسمح بتحديد ساعات الذروة/الهدوء لتطبيق حدود السرعة (`maxSendKbps` / `maxRecvKbps`) أو الإيقاف التلقائي لمجلدات محددة.
  2. عرض قوائم الجداول وحالة خدمات النفق ودرع الفدية في لوحة الويندوز (`gui/default/syncthing/syncds/`) ليتكامل الويب مع الأندرويد.
- **معيار التحقق والاختبار:**
  - اختبار Go لحساب نافذة الجدولة وتطبيق `pause_folder` / حدود السرعة في الوقت المحدد.

### 4.3 تحسين مشاركة الملفات المحمية وتصفحها (`Protected Share Links & Subtree Browser`)
- **الهدف:** توليد روابط مشاركة مؤقتة بكلمة مرور وعدد تنزيلات أقصى، مع واجهة موحدة في الويندوز والأندرويد.
- **الملفات المستهدفة:**
  - الويندوز: `lib/api/api_share_links.go`، `gui/default/syncthing/syncds/`.
  - الأندرويد: `ui/screens/folders/FoldersScreen.kt`، `ui/screens/MonitorViewModel.kt`.
- **آلية التنفيذ التقنية:**
  1. دعم `maxDownloads` + `expiresInMinutes` + `password` في `POST /rest/syncds/share/link` مع عداد ذري في الخادم.
  2. عرض حالة التحميل والرفع والمشاركة في نافذة متصفح الملفات بالأندرويد مع قائمة إجراءات مرتبة.
- **معيار التحقق والاختبار:**
  - اختبار Go يثبت انتهاء صلاحية الرابط فور بلوغ `maxDownloads` أو انتهاء المهلة.

---

## المحور الخامس: صقل الواجهة وتجربة المستخدم (`UI/UX Polish`)

### 5.1 توحيد الهوية البصرية وإلغاء الألوان الثابتة (`Graphite + IBM Plex Sans Arabic`)
- **الهدف:** إزالة أي ألوان مشفّرة يدوياً (`Hardcoded Hex`) وضمان دعم المظهر الفاتح والداكن و`AMOLED` في التطبيق والودجت.
- **الملفات المستهدفة:**
  - الأندرويد: `ui/theme/Theme.kt`، `ui/components/Components.kt`، `ui/widget/SyncDsWidget.kt`.
- **آلية التنفيذ التقنية:**
  1. استبدال `0xFF22C55E` و`0xFF3B82F6` و`0xFF14171C` في `LiveStatusDot` و`HealthRingGauge` و`SyncDsWidget` برموز `MaterialTheme.colorScheme` / `GlanceTheme` الدلالية.
  2. الإبقاء على الأيقونة الرسمية المتكيفة لـ Sync DS (`ic_launcher`) والخط الرسمي `IBM Plex Sans Arabic`.
- **معيار التحقق والاختبار:**
  - فحص بصري عبر Compose Preview / لقطات شاشة بالمظهرين الفاتح والداكن وRTL/LTR.

### 5.2 تنظيف الشاشات من التداخل والعمليات الصامتة (`Screen-by-Screen Unslop`)
- **الهدف:** معالجة كافة ملاحظات التدقيق البصري والتفاعلي في كل شاشة دون إضافة أي أزرار شكلية.
- **الملفات المستهدفة:**
  - `ui/screens/connect/ConnectScreen.kt`: إزالة القراءة التلقائية للحافظة عند الفتح (استبدالها بزر "لصق دعوة" صريح)، إضافة زر/حوار طلب إذن `POST_NOTIFICATIONS` على Android 13+، والتمرير التلقائي عند فتح الإدخال اليدوي.
  - `ui/screens/dashboard/DashboardScreen.kt`: إضافة سحب للتحديث (`PullToRefreshBox`) وحوار تأكيد قبل تنفيذ `pause_all`.
  - `ui/screens/devices/DevicesScreen.kt`: إضافة حالة تحميل (`busyDeviceIds`) لكل بطاقة جهاز لمنع التكرار عند النقر السريع.
  - `ui/screens/folders/FoldersScreen.kt`: إزالة قيد `folders.take(3)` في اختيار مجلد النسخ الاحتياطي، وعرض حالة آخر نسخ احتياطي، وإضافة حالة فارغة في متصفح الملفات، وجمع أزرار الملف الأربعة في قائمة `DropdownMenu` (`MoreVert`) لمنع قص أسماء الملفات الطويلة.
  - `ui/screens/remote/RemoteControlScreen.kt`: إضافة حوار تأكيد لزر `Wake-on-LAN` وإخفاؤه عند غياب `macAddress`، وإظهار شريط خطأ واضح عند فشل جلب `Telemetry` أو `Audit`.
  - `ui/screens/settings/SettingsScreen.kt`: تحويل صف الأزرار الأربعة المزدحم إلى `FlowRow` حتى لا تُقصّ التسميات العربية، وإضافة حوار تأكيد قبل حذف الخادم، واستخدام `FlowRow` لشرائح المظهر `ThemeMode`.
- **معيار التحقق والاختبار:**
  - بناء `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` بنجاح، والتحقق من خلو الشاشات من قصّ النصوص عند تكبير الخط (`fontScale = 1.3`) وفي الشاشات الضيقة (`360dp`).
