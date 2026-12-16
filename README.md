# Ivy Wallet · محفظة آيفي

An independent Android edition based on [Ivy Wallet](https://github.com/Ivy-Apps/ivy-wallet) at `eb08c930`, distributed under [GPL-3.0](LICENSE). It installs separately from official Ivy. Import an official Ivy backup during setup or through Settings.

**[Download the latest signed APK](https://github.com/DevAbdoTolba/ivy-wallet/releases/latest/download/Ivy-Wallet.apk)** · [Checksum](https://github.com/DevAbdoTolba/ivy-wallet/releases/latest/download/Ivy-Wallet.apk.sha256)

The links become available after the first successful signed release. Test with a copy of your data before using the app for live accounts.

## English

- Open **More → Wallet tools** for SMS, people, group bills and backups. Android 13 and later support per-app language selection in system settings.
- **SMS** is opt-in. Grant access, enter an exact sender, and enable monitoring. Preview messages from a chosen start date or paste a financial message. Select the changing text, then choose its role. Keep the account suffix and direction words fixed. Assign a wallet and review the preview before saving. Retry unresolved messages after teaching a new rule. If Android restricts SMS access, use paste. A sender name alone cannot prove a message is genuine.
- Select **final balance** only for templates that include the actual closing balance. Each wallet requests approval of its first discrepancy each Monday-based local week. Later automatic corrections can be reversed in balance history. Review historical imports against the opening balance. Keep unknown messages for review.
- Open a transaction’s **Photos & receipt** to attach camera or gallery images. Check OCR, especially handwriting, quantities, discounts, totals and any uncertain lines. Scanning runs locally. Each photo is stored as a resized JPEG. Save the receipt details before splitting.
- **Groups** runs on one phone. Select the participants for each line, record merchant payments and repayments, and confirm incoming SMS links. At closing, review every movement. Only your outstanding debts become loans. Tap a linked transaction to see the original split. Share the settlement as an image.
- **People** supports multiple loans per person. Enter a total and optional item checklist, then allocate a payment across open items in the same direction and currency. Use an existing SMS movement only once. Reverse a payment from the person’s statement.
- **Local backups** uses a fixed folder selected with Android's folder picker. Create a dedicated folder such as Documents/Ivy Wallet. Choose a passphrase of at least eight characters and keep it separately. Save the entire directory, including Pictures, when moving phones. Losing the passphrase prevents recovery. Android may delay background backups or require selecting the folder again. Check the verification timestamp before uninstalling. The original unencrypted Ivy export covers basic data only.

## العربية

- افتح **المزيد ← أدوات المحفظة** للوصول إلى الرسائل والأشخاص والمجموعات والنسخ الاحتياطية.
- أضف اسم المرسل كما يظهر على الهاتف ثم فعّل متابعة الرسائل. يمكنك معاينة الرسائل السابقة أو لصق رسالة يدوياً. حدّد المبلغ أو الرصيد أو الرسوم أو المرجع واختر نوع كل حقل. اترك رقم الحساب وكلمات الإيداع أو السحب ثابتة. لا تعتمد الرصيد إلا إذا كان رصيد المحفظة النهائي.
- ستطلب المحفظة موافقتك على أول فرق في كل أسبوع يبدأ يوم الاثنين. يمكن مراجعة التسويات وعكسها. إذا منع أندرويد الوصول إلى الرسائل، استخدم اللصق اليدوي.
- أضف صورة من شاشة المعاملة وراجع الأسعار والكميات المكتوبة بخط اليد قبل تقسيم الفاتورة. حدّد نصيب كل شخص وسجّل المدفوعات والباقي. عند إغلاق المجموعة تتحول المبالغ المتبقية الخاصة بك فقط إلى ديون.
- افتح حساب الشخص لسداد دين على دفعات أو توزيع دفعة واحدة على عدة بنود. اربط المعاملة البنكية الموجودة لتجنب تسجيل المبلغ مرتين.
- اختر مجلداً ثابتاً للنسخ الاحتياطية واحفظ عبارة المرور خارج التطبيق. احتفظ بالمجلد كاملاً مع الصور. بعد إعادة التثبيت اختر المجلد وأدخل العبارة ثم اختر أحدث نسخة سليمة. لا يمكن استعادة نسخة مشفرة دون عبارة المرور.

## Try it with sample data · تجربة ببيانات وهمية

Use a separate test wallet starting at **EGP 1,000**. Keep SMS monitoring off and try one of the examples below with sender `Demo`. These actions change the test wallet.

ابدأ بمحفظة تجريبية منفصلة رصيدها **١٠٠٠ جنيه**. اترك متابعة الرسائل مغلقة، واكتب `Demo` في خانة المرسل والصق إحدى الرسالتين فقط. هذه الخطوات تغيّر رصيد محفظة التجربة.

> Paid 120.00 EGP. Fee 2.00 EGP. Balance 878.00 EGP.

> تم خصم ١٢٠٫٠٠ جنيه. رسوم ٢٫٠٠ جنيه. الرصيد ٨٧٨٫٠٠ جنيه.

1. Select **Review → Expense**, select the test wallet and mark the three numbers as **Amount**, **Fee** and **Balance**. Check the preview and choose **Apply once**. Two debits should leave EGP 878.
2. Start a group with Ali. Split a single EGP 120 meal equally. Link the existing EGP 120 debit as your payment to the merchant. Leave the fee separate. Record an EGP 40 payment from Ali to you and close the group. The wallet should have EGP 918 and Ali should owe you EGP 20.
3. Open Ali in **People**. Collect EGP 5 in cash into the same wallet. Check for a balance of EGP 923 and EGP 15 outstanding. Use **Back up now** after configuring a test folder and confirm the manual timestamp.

اختر **مراجعة ← مصروف** وحدد محفظة التجربة. علّم الأرقام بالترتيب **المبلغ** ثم **رسوم** ثم **الرصيد**، وراجع الأرقام واختر **تطبيق مرة واحدة**. بعد الخصم والرسوم يتبقى ٨٧٨ جنيهاً.

أنشئ مجموعة مع علي وقسّم وجبة بقيمة ١٢٠ جنيهاً بالتساوي. اربط عملية الخصم الموجودة بقيمة ١٢٠ جنيهاً بدفعتك للمطعم واترك الرسوم منفصلة. سجّل أن علي دفع لك ٤٠ جنيهاً، ثم أغلق المجموعة. يصبح الرصيد ٩١٨ جنيهاً ويتبقى لك عند علي ٢٠ جنيهاً.

افتح حساب علي وسجّل تحصيل ٥ جنيهات نقداً في المحفظة نفسها. يصبح الرصيد ٩٢٣ جنيهاً ويتبقى لك ١٥ جنيهاً. بعد اختيار مجلد تجريبي وتهيئة النسخ الاحتياطي، اختر **نسخ احتياطي الآن** وتحقّق من وقت النسخة اليدوية.

## Build and publish

Use JDK 17, Android platforms 35 and 36 and build tools 35.0.0. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-configuration-cache`. The preview uses the local Android debug key and the `.debug` package suffix. Install release builds for stable signed updates.

For the initial publication from a Git checkout, run `scripts/publish-wallet.sh` on a trusted computer authenticated with GitHub CLI as DevAbdoTolba. It creates an empty public standalone repository, checks that the destination has the requested canonical name, verifies the existing signing certificate against `scripts/release-cert.sha256`, sets the four Actions secrets and pushes main. Keep an encrypted offline copy of `~/.ivy-wallet-signing` (including `release.jks` and `password`) and restore it on the publishing computer before running the script. Android updates require the original key. The original repository and ivy-wallet-old are never push destinations.

The APK workflow tests and builds previews for branches. Successful main builds use SIGNING_STORE_BASE64, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS and SIGNING_KEY_PASSWORD to publish signed releases. Model provenance and licenses live in app/src/main/assets/ocr.
