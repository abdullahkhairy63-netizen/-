# عملية الربط الأولى — المتحري الصغير

هذه العملية تُنفّذ مرة واحدة بعد اكتمال تجهيز التطبيق. لا ترسل أي Token أو Secret أو Telegram login code في المحادثة.

## النتيجة المطلوبة

- Worker: `teleconnect-api`
- D1: `teleconnect-db`
- BotFather bot يعمل من داخل Cloudflare Worker (لا VPS ولا سيرفر منفصل).
- المالك يسجّل Telegram من التطبيق، والتطبيق ينشئ قناة خاصة ويربط البوت ويولّد رابط دعوة ويحفظه في D1.
- المشاهد يسجّل بحسابه، والتطبيق يستخدم رابط الدعوة تلقائيًا للانضمام، ثم يشغّل الرسائل المعتمدة داخل التطبيق.
- Cloudflare لا ينقل ملفات الفيديو.

## أ) تجهيز GitHub مرة واحدة

من المستودع `abdullahkhairy63-netizen/-` افتح:
`Settings → Secrets and variables → Actions`

**Repository secrets**:
- `CLOUDFLARE_API_TOKEN`: توكن Cloudflare بصلاحية إدارة Worker وD1 لهذا الحساب فقط.
- `CLOUDFLARE_ACCOUNT_ID`: Account ID الخاص بحساب Cloudflare.
- `TELEGRAM_API_ID`: API ID من `my.telegram.org`.
- `TELEGRAM_API_HASH`: API Hash من `my.telegram.org`.

**Repository variables**:
- `TELECONNECT_API_BASE_URL`: عنوان Worker النهائي بصيغة `https://اسم-العامل.النطاق.workers.dev` من غير `/v1`.

لا تضع BotFather token هنا؛ مكانه Cloudflare Worker Secrets.

## ب) تجهيز Cloudflare

1. افتح Cloudflare Dashboard ثم `Workers & Pages → D1 SQL Database → Create database`.
2. أنشئ قاعدة باسم `teleconnect-db`.
3. انسخ **Database ID** الحقيقي.
4. في GitHub افتح الملف `cloudflare/worker/wrangler.toml` على فرع `feature/teleconnect-rebuild`، واستبدل فقط:
   `REPLACE_WITH_CLOUDFLARE_D1_DATABASE_ID`
   بالـ Database ID الحقيقي. لا تغيّر اسم القاعدة أو Binding `DB`.
5. أنشئ Worker باسم `teleconnect-api` من مجلد `cloudflare/worker` باستخدام ملف `wrangler.toml` الموجود بالمستودع. لا تستخدم Root Directory = `/`.

### Worker Variables
من `Workers & Pages → teleconnect-api → Settings → Variables and Secrets` أضف:

- `TELEGRAM_BOT_USERNAME`: اسم البوت من غير `@`.
- `TELEGRAM_WEBHOOK_URL`: اتركه حتى يظهر عنوان Worker النهائي، ثم أضف `/v1/telegram/webhook` إلى آخره.
- `TELEGRAM_APPROVER_IDS`: اتركه فارغًا مبدئيًا؛ حساب المالك الموثّق يُضاف تلقائيًا كموافق.
- `ALLOWED_ORIGINS`: اتركه فارغًا للتطبيق الأصلي ما لم نضف لوحة ويب مستقلة.

### Worker Secrets
أضفها من نفس صفحة Variables and Secrets كـ **Secrets** وليس Variables:

- `SESSION_SECRET`: قيمة عشوائية قوية مستقلة.
- `BOOTSTRAP_TOKEN`: قيمة عشوائية قوية مؤقتة لتأسيس أول مالك.
- `TELEGRAM_BOT_TOKEN`: توكن البوت من BotFather.
- `TELEGRAM_WEBHOOK_SECRET`: قيمة عشوائية قوية مستقلة لحماية Webhook.

لا تضع أيًا من هذه القيم في ملفات GitHub أو داخل APK أو في المحادثة.

## ج) نشر Worker وقاعدة البيانات

بعد مراجعة Database ID والمتغيرات والأسرار:
1. افتح GitHub → Actions → `Deploy Cloudflare API`.
2. اختر `Run workflow` على فرع `feature/teleconnect-rebuild`.
3. شغّل العملية مرة واحدة وانتظر نجاح تطبيق D1 migrations ثم نشر Worker.
4. افتح عنوان Worker وأضف `/health`؛ يجب أن يرجع `ok: true`.
5. حدّث GitHub Actions Variable `TELECONNECT_API_BASE_URL` بعنوان Worker الأساسي.

لا تنشر من Cloudflare Git integration بالتوازي؛ استخدم Workflow حتى تُطبّق D1 migrations قبل النشر.

## د) بناء التطبيق بعد إضافة بيانات Telegram

بعد حفظ `TELEGRAM_API_ID` و`TELEGRAM_API_HASH` في GitHub Secrets وحفظ `TELECONNECT_API_BASE_URL` في Variables، شغّل Workflow `TeleConnect Native Android CI` من فرع `feature/teleconnect-rebuild` ونزّل Artifact الناتج. لا تستخدم APK قديمًا بُني قبل ضبط هذه القيم.

## هـ) تأسيس المالك والقناة الخاصة من التطبيق

1. افتح التطبيق لأول مرة؛ سيتحقق من `/v1/setup/status`.
2. اضغط `بدء تأسيس المالك`.
3. سجّل دخول حساب Telegram الذي سيملك القناة.
4. أدخل اسم مستخدم البوت، واسم دخول المالك وكلمة مروره، و`BOOTSTRAP_TOKEN` في شاشة التأسيس داخل التطبيق فقط.
5. ينشئ التطبيق قناة خاصة باسم المنصة، ويضيف البوت بصلاحية النشر المحدودة، وينشئ رابط دعوة، ثم يرسل هوية المالك والقناة والرابط إلى Worker للتحقق والحفظ.
6. يتحقق Worker من أن حساب Telegram هو منشئ القناة وأن البوت مشرف فيها، ثم يقفل تأسيس المالك نهائيًا.
7. بعد نجاح التأسيس، احذف `BOOTSTRAP_TOKEN` من Worker Secrets. لا تحذف `SESSION_SECRET` أو بقية الأسرار.

## و) تفعيل Webhook واختبار البوت

1. تأكد أن `TELEGRAM_WEBHOOK_URL` مضبوط على عنوان Worker النهائي مع `/v1/telegram/webhook`.
2. من التطبيق اختر `دخول الإدارة` بحساب المالك.
3. افتح قسم ربط Telegram في لوحة المالك، وافحص الحالة ثم اطلب تسجيل/تصحيح Webhook.
4. تأكد أن الحالة تعرض تطابق عنوان Webhook، وأن البوت مشرف في قناة المالك.
5. أنشئ طلب رفع تجريبي، وارفع ملف اختبار كرد على رسالة الطلب في القناة، ثم اعتمده بحساب المالك.
6. لا تعتبر الملف منشورًا لمجرد اعتماد البوت؛ يجب إكمال حالة الاستيراد والنشر في الكتالوج.

## ز) اختبار المشاهدة

1. من جهاز/حساب Telegram مستقل، افتح التطبيق واختر المشاهدة.
2. عند أول تشغيل فيديو، سجّل دخول حساب المشاهد.
3. التطبيق يجلب رابط الدعوة المحفوظ وينضم للقناة الخاصة تلقائيًا دون مطالبة المشاهد بنسخ الرابط.
4. اختبر تشغيل الفيديو والبحث والتقديم والرجوع، ثم اختبر بحساب مشاهد ثانٍ والمالك هاتفه مغلق.

## حدود مهمة

- لا تنشئ القناة يدويًا؛ التطبيق ينشئها تحت حساب المالك.
- لا تجعل القناة عامة؛ تبقى خاصة.
- لا ترسل التوكن أو كود Telegram أو كلمة مرور التحقق بخطوتين في ChatGPT.
- لا يوجد VPS أو R2 أو وسيط فيديو على Cloudflare.
- لا تُدمج الفرع إلى `main` ولا تُصدر نسخة إنتاج قبل نجاح اختبارات المشاهدة الحقيقية.
