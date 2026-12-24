# Two early bugs

Both were found during development. No users, testers or Crashlytics reports were involved: the app has not been released, and Firebase has never been connected.

| Bug | Cause | Test |
|---|---|---|
| Amounts typed with another locale's decimal separator or digits were rejected, for example `12٫50` in `ar-EG` | `AmountParser` only knew `.`, `,` and ASCII digits | `AmountParserTest.localeSpecificDecimalSeparator_isSupported`, `AmountParserTest.arabicIndicDigits_areSupported` |
| A repeated upload could create the same expense twice | Uploads had no stable key | `OfflineFirstExpenseRepositoryTest.concurrentSync_uploadsExactlyOnce_andLeavesOneKeyedRow`, `AppTest.changesMadeOffline_reachTheServerOnce` |

The second fix first used `ExistingWorkPolicy.KEEP`. That dropped changes made while a sync was running, so it is now `APPEND_OR_REPLACE`.
