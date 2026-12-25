# Kharcha: Android expense tracker

A personal money manager for Android (Kotlin + Jetpack Compose + Room), modeled on the Axio / Walnut style of tracking.
Starting categories and accounts are a neutral sample; everything can be edited in the app (see **Nothing personal in the app**).

## Features

| Area | What it does |
|---|---|
| **Transactions** | Expense, income and transfer entries with category, sub-category, account, date/time, merchant, note and tags. Grouped by day, with type filters. |
| **SMS auto-tracking** | Reads bank, card and UPI alerts, both as they arrive and by scanning the inbox. Pulls out the amount, debit or credit, merchant and the last 4 digits of the account, then matches the account and guesses the category. It learns from your corrections, so the next payment to the same merchant is categorised for you. You can review each one or have them added automatically. |
| **Payment notifications** | Records payments from the notifications of UPI apps (Google Pay, PhonePe, Paytm, BHIM, CRED…), bank apps and bank emails, for payments the bank sends no SMS about. See below. |
| **Safe to spend & forecast** | What is free per day until salary day, a 35-day balance forecast, and a warning when an account will run short. See below. |
| **Regular payments** | Finds subscriptions by itself; flags price rises, renewals and ones you may have forgotten. |
| **Worth checking** | Double charges, unusually large payments, a first payment to someone new, refunds that never came. |
| **Salary split** | When your salary arrives, suggests how much goes to each pot and account. |
| **Budgets** | Monthly budget per category. Overall progress, money left and a per-day allowance. Sections for Needs, Wants and Savings. |
| **Insights** | Donut chart by category, the 50/30/20 check (Needs ≤ 50%, Wants ≤ 30%, Savings ≥ 20% of income), daily spending, a 6-month spend and income trend against budget, top merchants, and spending by account. |
| **Accounts** | Bank accounts, credit cards, cash and wallets (Food Coupon), with live balances. Shows net worth, card dues, credit limit used and the card due day. |
| **Bills & scheduled** | Recurring bills and transfers (weekly to yearly) with reminders. "Auto-record" books them on the due date. One tap adds a monthly plan. |
| **Search** | Search by merchant, note, tag, amount, category or account, with filters. |
| **Data** | Export to CSV for Excel or Sheets, and backup and restore (locked with a password) through the system file picker (works with Google Drive). |
| **Google Drive sync** | Keeps two (or more) phones in step through a private folder in your own Google Drive. See below. |
| **Household** | Share the books with a partner. Each transaction records who paid. Home, Insights, Budgets and Search get a **Together / Me / Partner** switch, Insights shows who spent what, and you can pick "Paid by" when adding. |
| **Other** | Fingerprint, face or screen-lock app lock. Light, dark or system theme. The budget month can start on your salary day. You can change the currency symbol. |

## Look and feel

The app follows iPhone design: Apple system colours, large titles that shrink as you scroll, "‹ Back" buttons, an iOS tab bar, segmented controls, iOS switches and alerts, and Settings-style grouped lists. Add buttons (+) sit in the top bar instead of floating. Light, Dark and Black themes all use the iOS palette. The text uses the phone's own font at iOS sizes (Apple's San Francisco font cannot be bundled), and blur effects are left out to save battery. The shared pieces are in `ui/ios/Ios.kt` and `ui/theme/Theme.kt`.

## Credit cards

- **Bill payments are transfers.** Paying a card bill moves money from your bank to the card; it is not spending (that was counted when you used the card) and not income. From SMS, the bank's "debited ... towards credit card" message and the card's "payment received" message are recognised and merged into one transfer, also when paid through CRED. A payment you already entered yourself is not added again.
- **Statements.** Set a card's statement day and due day (Accounts → card → edit). The card page shows the last bill, how much of it is paid, what is left and by when, and what has been spent towards the next bill. "Pay bill" opens a transfer with the amount filled in.
- **Reminders.** With bill reminders on, you get a notification from 3 days before a card's due date while some of the bill is unpaid.
- **Refunds** take the money off the purchase's category (and your budget) instead of counting as income. They come from SMS automatically, or switch on "Refund" when adding an expense. Cashback still counts as income.
- **Cards that share one bill** (an add-on card, or cards on a shared limit): edit the add-on card and choose the main card under "Shares one bill & limit with". They then show as one bill with one limit, and each card's share is listed under it. SMS from either card are matched by their last 4 digits.

## Accounts from SMS (1.5.0)

- Turn on SMS tracking (or tap "Find my accounts" on Home) and the app reads the last year of bank SMS on the phone and adds the accounts and cards it finds, named by bank and last 4 digits. Nothing is preset.
- A number is added only when its own bank reported spending on it at least twice, the last time within 6 months. Numbers that only received money are left out, since they are often someone else's.
- A new account or card is added when its second payment SMS arrives; the first payment moves to it.
- An account you already made for that bank, with no number yet, gets the number instead of a second account. If several fit, the app asks. An account you delete is not added again.
- Balances are not in every SMS, so you enter those yourself.

## Transfers between your own accounts

A debit on one of your accounts and a credit of the same amount on another become one transfer, not spending and income.

- **Same bank reference in both messages:** joined, up to 4 days apart.
- **No reference to compare:** joined within 1 hour (2 hours when a message names you), if only one pair fits and neither message names a shop or someone else.
- **Unsure** (up to 6 hours apart, several that fit, or someone else named): Home asks "Is this a transfer between your accounts?". Until you answer, both count.
- **Never:** different references, refunds and reversals, two pots of one account, or a payment already paid back.
- **Wrong?** Open the transfer and tap "Not a transfer". Both entries come back and aren't joined again.

## Reimbursements

When money comes back for something you paid (an office claim, a friend's share of dinner), record it against that expense instead of as income:

- Open the expense, then tap **Add reimbursement**. It lists money-received SMS since the expense, both those waiting in Detected and those already added as income, plus **Enter manually**. Picking an SMS fills the form from it. An SMS already added as income becomes the reimbursement, so it isn't counted twice.
- You can also add Income and choose **Pays back an expense?**. A detected credit SMS has a **Reimbursement?** button.
- Only the part not paid back counts as spending. A ₹5,000 trip with ₹4,000 reimbursed shows as ₹1,000 in Travel, budgets and Home, and income is unchanged.
- Lists show the expense and its reimbursements as **one row** at the amount you really spent (−₹1,000, "₹4,000 reimbursed"). Tap it to see each repayment. The repayment keeps a row of its own only where its expense isn't listed: on the page of the account the money went into, or in a later month.
- You can't pay back more than was spent. A reimbursement follows its expense's category and owner. Deleting the expense deletes its reimbursements too.
- Stored as an expense with a negative amount, linked by `reimburses` (the expense's uid), so every total nets out without special cases. It syncs like any other transaction.

## Reliability

- **SMS:** a message that comes in live and is later found by *Scan inbox* is recognised as the same one (same sender and text within 6 hours), even though the two report different times. Processing is serialised, so the bank's and the card's message for one bill payment merge reliably. One bad message can't crash the app.
- **Scheduled payments:** each due payment has a fixed id (`bill:<uid>:<day>`), so overlapping background runs record it once. Failed runs are retried by WorkManager.
- **Writes:** every multi-step change runs in one database transaction (a reimbursement with its SMS status, a scheduled payment with its next date, a category with its sub-categories). Screens go through `Repository` and never touch the database directly.

## Nothing personal in the app

Every install starts the same: neutral categories without budgets, a "Cash" and a "Bank account" (`data/Seed.kt`), and no bills or transactions. Each person's own details exist only on
their phone. There is no way to build someone's own data in, and `checkNothingPersonal` runs after every app build: it fails if the finished file holds any bundled data file, the
builder's user name or folder, or a word listed in `private/never-publish.txt` (one per line, never committed).

## Build

You need JDK 17 and the Android SDK (the SDK path is set in `local.properties`).

```powershell
.\gradlew.bat assembleDebug
```

The APK is written to `app\build\outputs\apk\debug\app-debug.apk`. To install it on a phone connected with USB debugging on:

```powershell
D:\Android\sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

`.\gradlew.bat assembleRelease` builds a smaller, minified APK. It is signed with the debug key.

> The app reads SMS, which Google Play allows only for default SMS apps. Sideload the APK; don't publish it to Play.

## Google Drive sync (two phones)

Each phone keeps its own full copy of the data and merges changes through a shared folder (see Household below) or, alternatively, a hidden app folder in your Google Drive
(scope `drive.appdata`; the app can't see any of your other Drive files). Each phone writes only its own file, so two
phones syncing at the same moment can't overwrite each other.

- **When it syncs:** about 30 seconds after an edit, whenever the app is opened, and every ~6 hours in the background (only with network and a non-low battery).
- **Conflicts:** per record, the most recent edit wins. Deletions sync, and an edit made after a deletion brings the record back.
- **Defaults merge, not duplicate:** both phones create the same default categories and accounts with identical IDs.
- **SMS:** only the phone with the SIM sees the SMS. Detected transactions reach the other phone through sync.

### Sharing with a partner (Household): shared folder, two Google accounts

No Google Cloud setup and no shared login needed:

1. In the Google Drive app create a folder (e.g. "Kharcha") and share it with your partner as an **Editor**.
2. Partner: open the shared folder in Drive and choose **Add shortcut to Drive** so it shows up under My Drive.
3. Your phone: **More -> Sync between phones**, enter your name, tap **Use a shared folder** and pick that folder.
   The first phone in an empty folder starts the household.
4. Partner's phone: the same steps. It doesn't sync yet; it leaves a join request in the folder and shows
   "Waiting for approval".
5. Your phone shows "<name> wants to join" (on Home, in Sync between phones, and as a notification). Tap **Approve**.
   Their phone connects within seconds while its Sync screen is open, otherwise at its next sync.

Until approved, the new phone sees none of the household's entries and shares none of its own. Decline is final
for that request (the phone can ask again). **Connected phones** lists everyone; **Remove** stops a lost phone
getting new entries. Phones already syncing through a folder before this version stay connected without approval.

This is a consent step between people who already share the folder; who can open the folder at all is decided by
the folder's own sharing (Google Drive's share settings). There is no phone-number linking: that needs a server.

Home, Insights and Budgets then get a **Together / Me / Partner** switch. Each phone writes only its own small file in the
folder and merges the other's, so nothing is overwritten. Any folder works (Drive, a Syncthing folder, ...), because it
uses Android's standard folder picker. New phone? Pick the same folder, then tap **This is me** next to your name.

Not tested against a real Google Drive folder (only a local folder on an emulator). If the Drive folder doesn't show in the
picker, step 2 is the usual cause. Drive can take a few seconds to push a change to the other phone.

Limits: accounts, categories, budgets and bills are shared by both people. Only transactions have an owner, so budgets
compare the combined or the selected person's spending against the same household budget.

### Automatic categories

Pick a category once for a merchant and Kharcha remembers it (also bank SMS already waiting for review from that
merchant are updated, and what your partner picks reaches your phone by sync). Next time you type the same or a similar name
(e.g. "Raju Kirana" then "Raju Kirana Store"), the category and sub-category fill in and show "auto". Choose another
one and your choice wins and is remembered instead. Bank SMS and imports use the same memory.

### Battery and memory

Screens only observe the database while visible. Background sync is every ~6 hours and bill checks daily. Cards are flat (no shadows).
**More → Theme → Black** turns OLED pixels off to save display power. The release build is minified with unused resources and languages removed.

### Optional: one Google account instead of a shared folder (needs Google Cloud setup)

Google only lets an app talk to Drive if the app is registered in a Google Cloud project. This takes about 10 minutes and is free.

1. Go to <https://console.cloud.google.com> and create a project (e.g. "Kharcha").
2. **APIs & Services → Library** → search **Google Drive API** → **Enable**.
3. **APIs & Services → OAuth consent screen** (or "Google Auth Platform") → User type **External** → fill in the app name and your email.
   - **Data access / Scopes** → add `.../auth/drive.appdata`.
   - **Audience:** either add every Google account you'll use as a **test user**, or click **Publish app**. Test mode
     makes Google ask you to sign in again every 7 days. `drive.appdata` is a non-sensitive scope, so publishing needs no Google review.
4. **APIs & Services → Credentials → Create credentials → OAuth client ID** → type **Android**:
   - Package name: `com.kharcha.app`
   - SHA-1 certificate fingerprint of the key this APK is signed with. Both the debug and release APKs from this project use
     your debug keystore. Print its fingerprint with:

     ```powershell
     keytool -list -v -keystore $env:USERPROFILE\.android\debug.keystore -alias androiddebugkey -storepass android | Select-String SHA1
     ```
5. Install the APK on both phones (**the same APK file**, so both are signed with the same key), then on each:
   **More → Google Drive sync → Connect Google Drive** and sign in with the same Google account.

If **Connect** shows an error such as "DEVELOPER_ERROR" or "10", the package name or SHA-1 in step 4 doesn't match the APK you installed.

Connect the phone that has your real data first; the second phone then merges with it.

## Tests

```powershell
.\gradlew.bat testDebugUnitTest          # SMS parser and sync merge rules (JVM)
.\gradlew.bat connectedDebugAndroidTest  # two simulated phones syncing through a fake Drive (needs an emulator/device)
```

## Vendors and categories from SMS

- `sms/MerchantDirectory.kt` is a built-in list of common Indian vendors (food, groceries, fuel, travel, pharmacies, bills, shopping…) with a clean display name and a category, built from real spending history. A new SMS is named and categorised from it on any phone; "ETERNAL LIMITED" shows as "Zomato".
- Order of precedence: your own corrections (learned merchant rules) → the vendor list → generic keywords.
- Card payments are recognised by CRED / CCBP wording, by amount matching a card's bill, or by a debit naming a card's last four digits.
- Money moved between your own accounts (a debit SMS and a credit SMS of the same amount within 2 hours, naming you or "self") is joined into one transfer, not spending plus income.

## Budget alerts, split purchases, loans

- **Budget alerts:** a notification when a category reaches 80% of its monthly budget and another when it goes over, once each per budget cycle. They follow every change to the cycle's transactions (SMS, hand-entered, or synced) and can be switched off in More → Budget alerts.
- **Split across categories:** on an expense, "Split across categories" divides it into parts, each with its own category and amount; the parts must add up to the total. Each part is stored as its own expense sharing a split id, so budgets, reports and balances stay right. Lists show one row with the whole amount; a category's own screen shows only its part. "Remove split" turns it back into one purchase.
- **Loans & EMIs (More → Loans & EMIs):** enter the amount, yearly interest, months and first due date; the EMI is calculated (or type the lender's figure). See what is left to repay, interest paid, and the full schedule. "Record EMI" books it as an expense from the chosen account. A bank SMS debit of the EMI amount (within a rupee) near the due date is linked to the loan automatically. Reminders go out before each due date. Loans sync between phones and are included in backups.

## Pots (sub-accounts)

For one bank account split into purposes (Holiday, Emergency…), open the pot account → edit → **Pot inside** and pick the main account. Pots are listed under it on Accounts, and the main account row shows the combined balance. Pick the categories whose spends should go to the pot: a bank SMS only names the main account, so an SMS expense in those categories is booked to the pot, and anything else stays in the main account. Money moves between a pot and its main account as an ordinary transfer. Pots sync and back up like other accounts.

## Bank balance check

When a bank SMS states a balance ("Avl bal Rs.12,345.67"), the app remembers the newest one for that account (on this phone only). The account page then shows "Bank balance check": what the bank said, what the app adds up to at that moment (the account plus its pots, ignoring later transactions), and the difference. "Match the bank" adjusts the account's opening balance by the difference. A difference usually means a missing transaction or a wrong opening balance, so look for a missing one first. Credit cards are not checked.

**Group by bank:** accounts named "HDFC - Holiday", "HDFC - Gifts" and so on can be put inside one "HDFC" account in one tap (a card at the top of Accounts offers it whenever two or more accounts share a bank prefix). Bank SMS are then matched to the bank account and routed to a pot by category.

## Match accounts from SMS

More → **Match accounts from SMS** reads your bank SMS (the last year, or an SMS backup file in the `{"listSms": [...]}` format) and lists the account and card numbers they mention: bank, account or card, last 4 digits, how many messages and the latest date. Each number gets a suggested app account (the bank's own account, most used number first); busy, recent card or account numbers with no matching account are suggested as new accounts. Choose, then Save: the account stores the last 4 digits and bank SMS are matched to it from then on. Nothing but the last 4 digits is kept, and the scan never leaves the phone.

## Debit cards (1.3.2)

A bank account can list the last 4 digits of its debit cards (Accounts -> open the account -> edit, or let **Match accounts from SMS** find them). Payments, withdrawals and refunds on
those cards are booked to that account, or to its pot for that category. Payments already recorded from such SMS move there when the card is added, unless you had picked another account yourself.
A debit card that isn't listed goes to the bank's own account, never to a credit card. Messages that only say "Card" are recognised by "BLOCK DC", or by an account balance and no credit limit.

## Versions

| Version | What changed |
|---|---|
| 1.0 | SMS tracking, budgets, pots, loans, sync |
| 1.1 | Read bank emails through the Gmail API; duplicate handling; security hardening |
| 1.2 | Gmail API reading removed. Payment notifications from UPI, bank and email apps instead: no Google setup, near-instant |
| 1.2.1 | An SMS up to 6 hours late is offered as a possible duplicate |
| 1.3 | Safe to spend, forecast, regular payments, unusual payments, salary split. Encrypted database and backups |
| 1.3.1 | Start fresh, and one page to enter every balance |
| 1.3.2 | Debit cards belong to a bank account; their payments go there |
| 1.3.3 | No "may run short" warning for an account whose balance hasn't been entered |
| 1.3.4 | Less background work, for the battery |
| 1.4.0 | The same neutral start for every user; nothing of the builder's own is in the app |
| 1.5.0 | Bank accounts, credit cards and debit cards are added from the user's own bank SMS |
| 1.5.1 | Two SMS about one transfer between the user's own accounts become one transfer, matched by the bank reference in both |
| 1.5.2 | Also joins a debit and a credit of the same amount within an hour, asks when unsure, and can undo it |
| 1.5.3 | Read the last 7 to 180 days of SMS again, also deleted entries and from before a fresh start; catches SMS missed while the app was closed |
| 1.5.4 | Full names from UPI addresses ("C Verma", not "C"); QR codes without a name are told apart by their address |
| 1.6.0 | Set aside for card bills: how much to move from each pot for what was spent on credit cards, with an editable mapping of categories to pots |
| 1.6.1 | Card bills: wallets and meal coupons are no longer taken for pots; see the payments behind every amount |
| 1.6.2 | Card bills: ignore an amount you don't want to move |
| 1.7.0 | Move from pots: spending paid straight from the expenses account (UPI, debit card) counts too, not only credit cards |

Built APKs are kept only on the owner's computer, in `releases/<version>/` (ignored by git).

### Going back to an older version

**From 1.3, never install an older version over it.** Older versions can't read the encrypted database, and Android would delete it. Instead:

1. In 1.3: **More -> Back up -> Save without a password**. Older versions can't open a password-protected backup.
2. Check that the file is there, then uninstall Kharcha.
3. Install the older version and use **More -> Restore from backup**. Delete the unprotected file afterwards.
4. If your own entries now show as "Partner", use **More -> Household -> This is me** next to your name. A fresh install counts as a new person until you do.

The backup holds transactions, accounts, categories, bills, loans, rules and people, not app settings, the sync connection or alerts still waiting under Detected.
Versions 1.0 to 1.2.1 share one database format, so going back among those keeps the data. Android only lets a debuggable app be downgraded, so it takes two steps:

```powershell
adb install -r releases\1.2\kharcha-1.2-rollback-step.apk
adb install -r -d releases\1.0\kharcha-1.0.apk
```

1.0 does not have the protections below. Turn off sync before going back: 1.0 would upload payments that were found only in notifications.

## Safe to spend, forecast and checks (1.3)

Everything here is worked out on the phone from what is already recorded (`money/`). Nothing is moved, paid or cancelled for you.

- **Safe to spend** = counted accounts, minus bills, EMIs, card dues, regular payments and scheduled transfers due before salary day, divided by the days left. It uses the *lowest*
  point on the way, so money due in later doesn't cover something due sooner, and an expected salary is never counted. Pots are left out except the everyday ones; choose the accounts under **Change**.
  Salary day is a month after the last income in the *Salary* category; without one, the end of the budget month.
- **Forecast**: 35 days per real bank account (with its pots), including usual everyday spending from the last 60 days. A notification comes only if planned payments alone cause a
  shortfall within 7 days. It is an estimate, and only as right as your balances: an account below zero is left out until you correct it, and so is one with nothing entered yet.
- **Regular payments** need about three evenly spaced charges (weekly: four; half-yearly and yearly: two). The app can't see whether you use something, so after six months it asks.
- **Worth checking**: the same amount at the same place within an hour; more than three times your usual top payment in a category; a first payment to a person (Rs 500+) or shop (Rs 2,000+).
  For refunds, switch on **Waiting for a refund** on the expense.
- **Salary split** uses your saved plan, else your scheduled transfers, else what you moved last month. You make the transfers in your bank's app.
- Notifications are under **More -> Money alerts**. Dismissals, plans and choices stay on the phone, encrypted, and are part of a backup.

## Battery (1.3.4)

- Android doesn't wake the app for ongoing notifications (music, downloads, calls); it ignored them anyway. Needs Android 12 or later.
- Payments recorded while the app is closed are synced together after 15 minutes. Edits made in the app still sync after 30 seconds, and opening it syncs at once.
- When Android starts the app unseen, it doesn't sync, reschedule its jobs or reconnect a notification reader that is already running.

## Start fresh (1.3.1)

**More -> Start fresh** erases every transaction and every SMS and notification saved in the app, sets all balances to 0 and opens **Enter balances**. Accounts, pots, categories,
budgets, bills, loans (EMIs already paid still count), shop names and settings stay. The phone's own SMS app isn't touched, and messages from before that moment are never read again.
With sync on it applies to the other phones too, and it only goes ahead if a sync works first. Restoring a backup made before it undoes it, except for the saved SMS texts, which are not in backups.

## Payment notifications (1.2)

From January 2027 banks need not send an SMS for payments of Rs 500 or less. **More -> Payment notifications -> Give notification access** lets the app
record them from other apps' notifications. If Android greys the switch out (it does for apps installed from an APK file):
phone **Settings -> Apps -> Kharcha -> ⋮ -> Allow restricted settings**, then try again.

- **Which apps.** `alerts/PaymentApps.kt` lists known UPI, bank and email apps. Each can be switched off, and any other app can be added.
- **What counts.** Only completed payments (`alerts/AlertText.kt`): not requests, dues, offers, cashback, failures or OTPs. A bank's alert must name an account or card, or carry a UPI reference.
- **Emails** can be faked, and a notification doesn't prove who sent one. It is added by itself only if it names one of your accounts by its last digits; otherwise it waits under Detected.
- **Limits.** A notification can be cut short before the amount, and one swiped away while the reader is stopped is lost. Many UPI apps notify only when you *receive* money;
  payments you make then come from the bank's app or email. Wording differs between apps and changes over time, so check the first few.

## Security and privacy

- **Network.** `net/GoogleHttp.kt` is the only code that opens a connection: HTTPS, Google Drive's API only, no redirects, capped replies, and only if you turn on Drive sync.
  A unit test fails if any other file does, or if the notification reader refers to network or sync code.
- **Notifications.** Android's permission covers every app. The app checks which app a notification is from first and never looks inside one from an app that isn't ticked.
  Only the text of a recognised payment is kept, on the phone.
- **Sync.** Payments known only from notifications, and names, categories and rules learned from them, are left out of sync (`sync/HeldBack.kt`) unless
  **Include in sync** is turned on. `AlertsStayHereTest` searches everything sync uploads for traces of them.
- **On the phone.** No Android cloud backup or device copy, not debuggable, nothing personal in logs, details hidden on a private lock screen, its own notifications not copied to watches.
- **Database** (1.3): encrypted with SQLCipher (AES-256). The key is random and wrapped by a key in Android's Keystore that can't leave the phone (`security/Vault.kt`). An older
  database is converted at the first start; the copy is checked before it replaces the original. A database that can't be opened is set aside, never deleted (`security/EncryptedDb.kt`).
  If the phone loses its key, the data can only come back from a backup or sync, so keep a backup.
- **Backups** (1.3): AES-256-GCM, with the key made from your password by PBKDF2 (600,000 rounds, `security/BackupCrypto.kt`). A forgotten password can't be recovered.
- **Not encrypted by the app:** sync files in a shared folder, CSV exports, backups saved without a password, and the small notes about merged duplicates (amounts and times) and app settings.
- Signed with the building computer's debug key (`~/.android/debug.keystore`). Keep a copy: without it the app can't be updated without losing its data. A Play Store release needs its own key.

## Duplicates

- Same UPI reference, amount and direction: one payment, merged when it arrives. A reversal is never merged into the payment it undoes.
- No reference: alerts from two different sources (SMS, or any one app) merge when the amount matches and they name the same account within an hour, the same shop within 15 minutes,
  or come almost together. Each pairs with only one from any other source, so two equal payments stay two.
- When the bank's SMS arrives after an app's notification, it becomes the main alert and corrects the account.
- Anything less certain (including an SMS up to 6 hours late) is recorded and listed under **More -> Duplicates** (and on Home) with **Keep both** / **Same, merge**.
- A merged transaction shows every alert; **This is a different payment** undoes the merge.
- The rules are in `data/Duplicates.kt`. Notes about merges stay on the phone.
