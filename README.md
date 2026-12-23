# Ivy Wallet · محفظة آيفي

An independent Android edition based on [Ivy Wallet](https://github.com/Ivy-Apps/ivy-wallet) at `eb08c930`, distributed under [GPL-3.0](LICENSE). It installs separately from official Ivy. Import an official Ivy backup during setup or through Settings.

**[Download the latest signed APK](https://github.com/DevAbdoTolba/ivy-wallet/releases/latest/download/Ivy-Wallet.apk)** · [Checksum](https://github.com/DevAbdoTolba/ivy-wallet/releases/latest/download/Ivy-Wallet.apk.sha256)

Find preview APKs under **Artifacts** in [APK builds](https://github.com/DevAbdoTolba/ivy-wallet/actions/workflows/apk.yml). Test with a copy of your data before using the app for live accounts.

## English

- Go to **Accounts → Link SMS** on a wallet. Grant SMS access and tap a sender from the phone’s inbox. You can also type the exact sender name or number. Linking starts monitoring that sender for this wallet. A wallet can have multiple senders. Moving a sender leaves past transactions in their original wallets.
- Tap the wallet’s **SMS** badge to see pending messages, processed messages and balance checks. Tap a sender for its last scan, **Watch new messages**, **Scan now**, **Older SMS** or **Unlink sender**. If Android restricts access, use **Paste**.
- Review the suggested amount, direction and fees before choosing **Confirm & remember**. To correct the suggestion, open **Edit amounts and fields**, select a value and choose its role. Keep account digits fixed. New links require approval by default. Turn on **Auto-post learned messages** in sender settings only for trusted patterns. Unknown and conflicting patterns stay in review. A sender name alone cannot prove authenticity.
- **More** has direct shortcuts for **SMS**, **Split bill**, **Backups** and **Loans**. Android 13 and later support per-app language selection in system settings.
- Select **final balance** only for templates that include the actual closing balance. Each wallet requests approval of its first discrepancy each Monday-based local week. Later automatic corrections can be reversed in balance history. Review historical imports against the opening balance. Keep unknown messages for review.
- Open a transaction’s **Photos & receipt** to attach camera or gallery images. Check OCR, especially handwriting, quantities, discounts, totals and any uncertain lines. Scanning runs locally. Each photo is stored as a resized JPEG. Save the receipt details before splitting.
- **Split bill** runs on one phone. Select the participants for each line, record merchant payments and repayments, and confirm incoming SMS links. At closing, review every movement. Only your outstanding debts become loans. Tap a linked transaction to see the original split. Share the settlement as an image.
- In **Loans**, type a name or tap a person. Choose **I lent** or **I borrowed**, check the wallet, enter the amount and save. The name doubles as the loan title. Under **Options** you can add a purpose, list items or turn off **Record in wallet** for money already recorded.
- Tap a person and choose **Collect** or **Repay**. Enter a partial payment or tap **Full amount**. Payments go to the oldest outstanding items first, within one direction and currency. **Options** lets you choose the split or link an existing transaction, including an SMS payment. Use **Payments** to edit or reverse a payment.
- **Local backups** uses a fixed folder selected with Android's folder picker. Create a dedicated folder such as Documents/Ivy Wallet. Choose a passphrase of at least eight characters and keep it separately. Save the entire directory, including Pictures, when moving phones. Losing the passphrase prevents recovery. Android may delay background backups or require selecting the folder again. Check the verification timestamp before uninstalling. The original unencrypted Ivy export covers basic data only.

## العربية

- افتح **الحسابات** واضغط **ربط الرسائل** على المحفظة المطلوبة. اسمح بقراءة الرسائل واختر اسم البنك أو الشركة من القائمة، أو اكتب اسم المرسل كما يظهر على الهاتف. يمكن ربط أكثر من مرسل بمحفظة واحدة. نقل مرسل إلى محفظة أخرى لا يغيّر معاملاته السابقة.
- اضغط على زر الرسائل في بطاقة المحفظة لعرض الرسائل المعلّقة والمسجّلة وتسويات الرصيد. اضغط على اسم المرسل لمعرفة وقت آخر فحص أو إيقاف المتابعة أو استيراد رسائل سابقة أو إلغاء الربط.
- راجع المبلغ ونوع العملية والرسوم واضغط **تأكيد وحفظ القالب**. للتصحيح افتح **تعديل المبالغ والحقول** وحدّد القيمة ثم اختر نوعها. احتفظ بأرقام الحساب ثابتة. يمكنك تفعيل **تسجيل الرسائل المعروفة تلقائياً** من إعدادات المرسل. تبقى الرسائل غير المعروفة بانتظار المراجعة.
- افتح **المزيد** للوصول مباشرة إلى الرسائل وتقسيم الفواتير والنسخ الاحتياطية والديون.
- ستطلب المحفظة موافقتك على أول فرق في كل أسبوع يبدأ يوم الاثنين. يمكن مراجعة التسويات وعكسها. إذا منع أندرويد الوصول إلى الرسائل، استخدم اللصق اليدوي.
- أضف صورة من شاشة المعاملة وراجع الأسعار والكميات المكتوبة بخط اليد قبل تقسيم الفاتورة. حدّد نصيب كل شخص وسجّل المدفوعات والباقي. عند إغلاق المجموعة تتحول المبالغ المتبقية الخاصة بك فقط إلى ديون.
- من **الديون** اكتب اسم الشخص أو اختره، ثم اضغط **أقرضت** أو **اقترضت**. راجع المحفظة وأدخل المبلغ واحفظ. من **خيارات** يمكنك إضافة الغرض أو تقسيم الدين إلى بنود أو إيقاف **تسجيل في المحفظة** إذا كنت قد سجلت المبلغ بالفعل.
- افتح حساب الشخص واختر **تحصيل** أو **سداد**. أدخل دفعة جزئية أو اضغط **المبلغ بالكامل**. تُسدّد البنود الأقدم أولاً لكل عملة واتجاه على حدة. افتح **خيارات** لتحديد حصة كل بند أو ربط معاملة موجودة من الرسائل. يمكنك تعديل الدفعة أو عكسها من **الدفعات**.
- اختر مجلداً ثابتاً للنسخ الاحتياطية واحفظ عبارة المرور خارج التطبيق. احتفظ بالمجلد كاملاً مع الصور. بعد إعادة التثبيت اختر المجلد وأدخل العبارة ثم اختر أحدث نسخة سليمة. لا يمكن استعادة نسخة مشفرة دون عبارة المرور.

## Try it with sample data · تجربة ببيانات وهمية

Use a separate test wallet starting at **EGP 1,000**. Keep SMS monitoring off and try one of the examples below with sender `Demo`. These actions change the test wallet.

ابدأ بمحفظة تجريبية منفصلة رصيدها **١٠٠٠ جنيه**. اترك متابعة الرسائل مغلقة، واكتب `Demo` في خانة المرسل والصق إحدى الرسالتين فقط. هذه الخطوات تغيّر رصيد محفظة التجربة.

> Paid 120.00 EGP. Fee 2.00 EGP. Balance 878.00 EGP.

> تم خصم ١٢٠٫٠٠ جنيه. رسوم ٢٫٠٠ جنيه. الرصيد ٨٧٨٫٠٠ جنيه.

1. Choose **Review**, check **Expense** and select the test wallet. Verify the suggested amount, fee and balance. Check the preview and choose **Apply once**. Two debits should leave EGP 878.
2. Start a group with Ali. Split a single EGP 120 meal equally. Link the existing EGP 120 debit as your payment to the merchant. Leave the fee separate. Record an EGP 40 payment from Ali to you and close the group. The wallet should have EGP 918 and Ali should owe you EGP 20.
3. Open Ali in **Loans**. Collect EGP 5 in cash into the same wallet. Check for a balance of EGP 923 and EGP 15 outstanding. Use **Back up now** after configuring a test folder and confirm the manual timestamp.

اختر **مراجعة** ثم **مصروف** وحدد محفظة التجربة. تأكد من المبلغ والرسوم والرصيد المقترح، وراجع الأرقام واختر **تطبيق مرة واحدة**. بعد الخصم والرسوم يتبقى ٨٧٨ جنيهاً.

أنشئ مجموعة مع علي وقسّم وجبة بقيمة ١٢٠ جنيهاً بالتساوي. اربط عملية الخصم الموجودة بقيمة ١٢٠ جنيهاً بدفعتك للمطعم واترك الرسوم منفصلة. سجّل أن علي دفع لك ٤٠ جنيهاً، ثم أغلق المجموعة. يصبح الرصيد ٩١٨ جنيهاً ويتبقى لك عند علي ٢٠ جنيهاً.

افتح حساب علي وسجّل تحصيل ٥ جنيهات نقداً في المحفظة نفسها. يصبح الرصيد ٩٢٣ جنيهاً ويتبقى لك ١٥ جنيهاً. بعد اختيار مجلد تجريبي وتهيئة النسخ الاحتياطي، اختر **نسخ احتياطي الآن** وتحقّق من وقت النسخة اليدوية.

## Build and publish

Use JDK 17, Android platforms 35 and 36 and build tools 35.0.0. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-configuration-cache`. The preview uses the local Android debug key and the `.debug` package suffix. Install release builds for stable signed updates.

To enable automatic signed updates after the initial push, use the latest reviewed main checkout with GitHub CLI authenticated as DevAbdoTolba and run `scripts/publish-wallet.sh --signing-only`. This checks the original certificate and repository, configures the four Actions secrets and starts the APK workflow. Preserve an encrypted offline copy of `~/.ivy-wallet-signing` (including `release.jks` and `password`). Android updates require the original key.

The APK workflow tests and builds previews for branches. Successful main builds use SIGNING_STORE_BASE64, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS and SIGNING_KEY_PASSWORD to publish signed releases. Model provenance and licenses live in app/src/main/assets/ocr.
