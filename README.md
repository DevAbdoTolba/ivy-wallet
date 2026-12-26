# Ivy Wallet · محفظة آيفي

An independent Android edition based on [Ivy Wallet](https://github.com/Ivy-Apps/ivy-wallet) at `eb08c930`, distributed under [GPL-3.0](LICENSE). It installs separately from official Ivy. Import an official Ivy backup during setup or through Settings.

**[Download the latest signed APK](https://github.com/DevAbdoTolba/ivy-wallet/releases/latest/download/Ivy-Wallet.apk)** · [Checksum](https://github.com/DevAbdoTolba/ivy-wallet/releases/latest/download/Ivy-Wallet.apk.sha256)

Find preview APKs under **Artifacts** in [APK builds](https://github.com/DevAbdoTolba/ivy-wallet/actions/workflows/apk.yml). Test with a copy of your data before using the app for live accounts.

## English

- Go to **Accounts → Link SMS** on a wallet. Grant SMS access and tap a sender from the phone’s inbox. You can also type the exact sender name or number. Linking starts monitoring that sender for this wallet. A wallet can have multiple senders. Moving a sender leaves past transactions in their original wallets.
- When two spellings of a sender are linked to different wallets, open the sender and select one wallet for future messages. Monitoring pauses until you confirm. Existing transactions stay in place. Alternate spellings require review.
- Tap the wallet’s **SMS** badge to see pending messages, processed messages and balance checks. Tap a sender for its last scan, **Watch new messages**, **Scan now**, **Older SMS** or **Unlink sender**. If Android restricts access, use **Paste**.
- **Automatic payments** is on by default for new links and links upgraded from 1006. Clear, completed payments in the linked currency post automatically, including when you import a batch of older messages. Ambiguous amounts, currency conflicts and potential duplicates stay in **Review**. Turn the switch off to approve every payment from a sender. Pasting or opening one older message is a manual preview.
- Open **Saved rules** to see real sample values. Tap a field or select text to assign amount, fee, balance, reference, merchant or date, then test another SMS. Saving a template rechecks eligible pending messages from that sender. Typing a one-off correction changes only that payment. To fix a posted amount, open **All SMS** and tap **Undo posting and review again** if it is still unallocated.
- Ivy discards login codes. A purchase code keeps a pending payment with the code removed. Allow notifications for a reminder three minutes after the SMS. Android can delay background work. Open the alert, then choose **Yes, I paid**, **Not paid** or link the existing transaction. Timers never post expenses. An unambiguous matching debit can resolve the request. Sender names alone do not establish authenticity.
- **More** has direct shortcuts for **SMS**, **Split bill**, **Backups** and **Loans**. Android 13 and later support per-app language selection in system settings.
- Select **final balance** only for templates that include the actual closing balance. Each wallet requests approval of its first discrepancy each Monday-based local week. Later automatic corrections can be reversed in balance history. Review historical imports against the opening balance. Keep unknown messages for review.
- Open a transaction’s **Photos & receipt** to attach camera or gallery images. Check OCR, especially handwriting, quantities, discounts, totals and any uncertain lines. Scanning runs locally. Each photo is stored as a resized JPEG. Save the receipt details before splitting.
- **Split bill** runs on one phone. Select the participants for each line, record merchant payments and repayments, and confirm incoming SMS links. At closing, review every movement. Only your outstanding debts become loans. Tap a linked transaction to see the original split. Share the settlement as an image.
- **Loans** gives each person one card. Tap a name for the dated statement. **Owed to me** and **I owe** stay separate for each currency. The person’s account is a view of loans and repayments. It adds no money to your wallet balance.
- Tap **+** for a loan. Enter the name and optional reason, choose **Borrow money** or **Lend money**, check the wallet and enter the amount. If the bank movement is already in Ivy, turn off **Create a Main Transaction** under **Options** and choose **Link a transaction** on the saved loan. Older Ivy loans stay separate until you choose **Link to a person**.
- Tap an entry for that loan’s original amount, progress and records. **Add item** saves one item immediately. Unassigned money stays in the loan. Use **Add record** for this loan or **Collect** / **Repay** for the person. Tap the amount for a partial payment. You can apply an existing transaction, including one from SMS. The link icon opens the wallet movement.
- On receipts and group bills, use **Add item** to enter a name and price. Tap **Qty** for quantity or a discount. Tap an existing row to edit it. Type the full price in English or Arabic digits. The preview includes the current line once, even during edits. **Left**, **Matched** and **Over** compare the items with the saved printed total, or the transaction amount if no printed total was saved. Only the checkmark or Done saves the item. Receipt changes never change the wallet amount.
- **Local backups** uses a fixed folder selected with Android's folder picker. Create a dedicated folder such as Documents/Ivy Wallet. Choose a passphrase of at least eight characters and keep it separately. Save the entire directory, including Pictures, when moving phones. Losing the passphrase prevents recovery. Android may delay background backups or require selecting the folder again. Check the verification timestamp before uninstalling. The original unencrypted Ivy export covers basic data only.

## العربية

- افتح **الحسابات** واضغط **ربط الرسائل** على المحفظة المطلوبة. اسمح بقراءة الرسائل واختر اسم البنك أو الشركة من القائمة، أو اكتب اسم المرسل كما يظهر على الهاتف. يمكن ربط أكثر من مرسل بمحفظة واحدة. نقل مرسل إلى محفظة أخرى لا يغيّر معاملاته السابقة.
- اضغط على زر الرسائل في بطاقة المحفظة لعرض الرسائل المعلّقة والمسجّلة وتسويات الرصيد. اضغط على اسم المرسل لمعرفة وقت آخر فحص أو إيقاف المتابعة أو استيراد رسائل سابقة أو إلغاء الربط.
- **تسجيل الدفعات تلقائيًا** مفعّل افتراضيًا للمرسلين الجدد والحاليين عند التحديث من ١٠٠٦. تُسجَّل العمليات المكتملة الواضحة بعملة المحفظة تلقائيًا حتى عند استيراد دفعة رسائل قديمة. تبقى المبالغ غير الواضحة والتكرارات المحتملة للمراجعة.
- افتح **القوالب المحفوظة** لعرض القيم الفعلية. اضغط على حقل أو حدّد النص لتعيين نوعه وجرّب رسالة أخرى. بعد الحفظ يُعاد فحص الرسائل المعلّقة المؤهلة. التصحيح اليدوي لمبلغ واحد يخصّ تلك العملية فقط. لتصحيح تسجيل سابق افتح **كل الرسائل** ثم **إلغاء التسجيل وإعادة المراجعة** إذا لم ترتبط العملية بسداد آخر.
- تُستبعد أكواد الدخول. يبقى طلب الدفع معلّقًا بدون حفظ الكود. اسمح بالإشعارات للتذكير بعد ثلاث دقائق من الرسالة. قد يؤخّر أندرويد الإشعار. اختر **نعم، دفعت** أو **لم أدفع** أو اربط المعاملة المسجلة. لا يخصم التذكير أي مبلغ.
- إذا ظهر اسم المرسل مرتبطاً بمحفظتين، افتحه واختر محفظة واحدة للرسائل الجديدة. تتوقف المتابعة حتى تؤكد اختيارك وتظل المعاملات السابقة في مكانها. الرسائل الواردة بصيغة مختلفة لاسم المرسل تحتاج إلى مراجعة.
- افتح **المزيد** للوصول مباشرة إلى الرسائل وتقسيم الفواتير والنسخ الاحتياطية والديون.
- ستطلب المحفظة موافقتك على أول فرق في كل أسبوع يبدأ يوم الاثنين. يمكن مراجعة التسويات وعكسها. إذا منع أندرويد الوصول إلى الرسائل، استخدم اللصق اليدوي.
- أضف صورة من شاشة المعاملة وراجع الأسعار والكميات المكتوبة بخط اليد قبل تقسيم الفاتورة. حدّد نصيب كل شخص وسجّل المدفوعات والباقي. عند إغلاق المجموعة تتحول المبالغ المتبقية الخاصة بك فقط إلى ديون.
- من **القروض** اضغط على اسم الشخص لمراجعة حسابه حسب التاريخ. يظهر ما لك وما عليك منفصلين لكل عملة. هذا الحساب يعرض القروض والدفعات ولا يضيف مبلغاً إلى رصيد المحفظة.
- اضغط **+** وأدخل اسم الشخص والسبب إن أردت. اختر **اقتراض مال** أو **إقراض مال** وراجع المحفظة والمبلغ. إذا سجّلت المعاملة من قبل فألغِ تحديد **إنشاء معاملة أساسية** من **خيارات** ثم اختر **ربط معاملة** بعد الحفظ. تظل القروض القديمة منفصلة حتى تختار **ربط بشخص**.
- اضغط على القرض لمعرفة أصله وما سُدّد منه. يمكنك **إضافة بند** واحد وترك المتبقي لوقت لاحق. اختر **إضافة سجل** لهذا القرض أو **تحصيل** أو **سداد** من حساب الشخص. اضغط على المبلغ لتعديله أو اربط معاملة موجودة من رسائل البنك. اضغط على رمز الرابط لعرض المعاملة.
- في الفواتير والمجموعات اضغط **إضافة بند** وأدخل الاسم والسعر. اضغط **العدد** لتغيير الكمية أو تسجيل خصم. لتعديل بند اضغط عليه. اكتب السعر بالأرقام العربية أو الإنجليزية. يُحتسب البند مرة واحدة أثناء التعديل. يظهر المتبقي أو الزيادة أو تطابق الإجمالي مع المبلغ المطبوع المحفوظ، أو مع مبلغ المعاملة إذا لم تحفظ إجمالي الفاتورة. اضغط علامة الصح أو «تم» لحفظ البند. تعديل الفاتورة لا يغيّر رصيد المحفظة.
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
