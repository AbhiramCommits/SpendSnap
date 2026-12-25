# SpendSnap

SpendSnap is an Android app for tracking expenses and receipts. It works without a connection: everything is saved on the phone first and sent to a small server when the network is back.
Take a photo of a receipt and the app fills in merchant, date and amount. The photo is read on the phone and never uploaded.
It is written in Kotlin with Jetpack Compose, Room, WorkManager, Hilt, Retrofit and ML Kit. The server uses Ktor and SQLite.

<img src="docs/images/list.png" width="260" alt="Expense list with month total and sync badges"> <img src="docs/images/insights.png" width="260" alt="Monthly insights by category">

**Environment:** a POCO M2 Pro phone with Android 12, and an Android 14 (API 34) emulator on an Apple Silicon Mac.

## Results

### Reading receipts

I measured this on 626 scanned Malaysian receipts from the public [SROIE dataset](https://github.com/zzzDavid/ICDAR-2019-SROIE) (ICDAR 2019). I tuned the rules on 197 of them and scored the other 429 afterwards. No shop is in both sets.

| Field | Tuning set (197 receipts, 63 shops) | Test set (429 receipts, 149 shops) |
|---|---:|---:|
| Date | 91.4% | **88.8%** |
| Total | 89.3% | **81.1%** |
| Merchant | 92.4% | **79.7%** |
| All three correct | 77.7% | **62.5%** |

- On the test set, the wrong total was filled in for 56 receipts and no total was found for 25. This is why the app asks the user to check the values and never overwrites something already typed.
- Recognising the text took 0.46 s per scan on the phone (median, 95th percentile 0.95 s) and 0.06 s on the emulator.

Numbers: [`results/receipts.json`](results/receipts.json). Script: [`scripts/receipt_accuracy.py`](scripts/receipt_accuracy.py).

#### Photos taken with the phone

Flat scans hide a problem: a handheld photo is tilted, so a price is not level with its label. I took 14 photos with the app, 5 of paper receipts and 9 of receipts on a computer screen. The first version often left the total empty.

| Field | First version | After straightening the text |
|---|---:|---:|
| Total | 6 of 14 | **11 of 14** |
| Merchant | 8 of 12 | 9 of 12 |
| Date | 7 of 10 | 7 of 10 |

- The app now turns the text upright and levels each part of the receipt on its own. The results on the scans did not change.
- No total was wrong. The three missing ones were left empty.
- Of the three paper receipts with a readable shop name, only one was read correctly. Logos and crumpled headers are the hard part.
- Two of the three wrong dates were US receipts on a phone that puts the day first: 11/04/26 became 11 April.
- I improved the app with these photos, so new receipts may do worse. A language model read the correct values from the photos. The photos are not in this repository.

Numbers: [`results/phone_photos.json`](results/phone_photos.json). One photo took about 1 second to read.

### Sync

The end-to-end test drives the installed app against the real server. It adds an expense, turns on airplane mode, edits that expense, adds one, adds and deletes another, and turns the network back on. The server ends up with exactly the two expected expenses and the new amount.

Building this test uncovered four bugs in the old sync, all fixed:

| Bug | Fix |
|---|---|
| An expense edited after its first sync was never updated on the server | Uploads are `PUT /expenses/{id}`, and the newest change wins |
| An edit made during an upload was marked as synced and lost | A row is only marked as synced if it hasn't changed since it was sent |
| A change made while a sync was running didn't start another sync | New work is queued behind the running sync |
| Deleted expenses stayed on the server | Deletions are kept as a marker until the server has confirmed them |

## Tested and not tested

| Tested | How |
|---|---|
| Amounts, CSV import, receipt rules, sync logic, screen state | 59 JVM tests |
| Server: login, newest change wins, deletions | 4 tests over HTTP |
| Screens, database, update from database version 1 to 2, text recognition | 7 tests on the phone and the emulator |
| Offline changes, photo with the camera app, CSV through the file picker | 3 end-to-end tests on the phone and the emulator |

Not tested:

- Accuracy on a larger set of paper receipts. Five are too few for a percentage.
- Phones other than the one above.
- Receipts from other countries. Date order follows the phone's language settings.
- Firebase. The code for Crashlytics and Analytics is there, but it has never been connected to a project. Without `google-services.json` the app writes to the log instead.
- A signed release and Google Play.

## How to run

You need JDK 17 or newer, Android SDK 34 and an emulator or phone.

```bash
./gradlew :app:installDebug
```

Without a server address the app uses a built-in fake one. To sync with the real server on your computer:

```bash
export SPENDSNAP_TOKEN=$(openssl rand -hex 16)
SPENDSNAP_DB=expenses.db PORT=8090 ./gradlew :server:run &
./gradlew :app:installDebug -Pspendsnap.apiUrl=http://10.0.2.2:8090 -Pspendsnap.apiToken=$SPENDSNAP_TOKEN
```

`10.0.2.2` is the computer as seen from the emulator. For a phone on a USB cable, run `adb reverse tcp:8090 tcp:8090` and use `http://127.0.0.1:8090`. Only debug builds may use these without HTTPS.

```bash
scripts/verify.sh              # format, static analysis, unit tests
./gradlew :server:test
scripts/ci_device_tests.sh     # emulator or phone tests with a real server
```

Xiaomi phones also need "Install via USB", "USB debugging (Security settings)" and, for the screen tests, the app permission "Display pop-up windows while running in the background".

Firebase setup is in [`docs/FIREBASE.md`](docs/FIREBASE.md) and the release steps are in [`docs/RELEASE.md`](docs/RELEASE.md).

## How it works

```mermaid
flowchart LR
    UI["Compose screens"] --> VM["ViewModels"]
    VM --> Reader["ReceiptReader (ML Kit)<br/>ReceiptParser (rules)"]
    VM --> Repo["ExpenseRepository"]
    Repo --> Room["Room database"]
    Repo --> Work["WorkManager sync"]
    Work --> API["Ktor server + SQLite"]
```

- Screens only read from the local database, so they look the same online and offline.
- `ReceiptParser` is plain Kotlin without Android code. It takes the recognised lines and their positions, repairs letters that look like digits, and picks the fields by rules.
- `:e2e` is a separate module that uses the app from the outside, like a user would.

## Limitations

- The server is for one person: one token, no accounts. Changes only go from the phone to the server, so a second phone would not receive them.
- Whoever has the app file can read the token in it. A public release needs real sign-in.
- "Newest change wins" uses the phone's clock.
- Receipt photos stay on the phone and are lost with it.
- Expenses have a currency field, but amounts in different currencies are added up without conversion.
- The text recogniser makes the release bundle bigger: 25.5 MB, up from 6.7 MB. The bundle has files for four processor types, and a phone downloads one of them.

## What I learned

- **A sync that works once can still lose data.** New expenses always arrived. Edits and deletions didn't, and no test had looked.
- **A fake server hides sync bugs.** Mine accepted everything, so the tests passed. A real one showed what was missing.
- **Test receipts need shops the rules have never seen.** Merchant accuracy fell from 92% to 80% on new shops.
- **The biggest number isn't the total.** Receipts also print the cash paid, the change and a tax table with its own "total".
- **An empty field is better than a wrong amount.** If the change can't be read, the app leaves the total empty.
- **Scans are not photos.** The same code found 81% of the totals on scans and 6 of 14 on my own photos. The text was read fine, but the rows didn't line up.
- **An emulator says little about speed.** Reading a receipt took eight times as long on a real phone.
