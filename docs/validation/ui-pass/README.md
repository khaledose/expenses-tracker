# UI pass — visual evidence

Captured on the `ui/pass` branch from `scripts/connected-test.ps1`'s screenshot
suite (`*ScreenshotTest`), then pulled with `adb pull` from
`/sdcard/Android/data/com.expensetracker/files/`.

## Device

- Emulator `expenses_api34` (`emulator-5554`), Android 14 / API 34, x86_64.
- 1080 × 2400 px, 420 dpi (density 2.625), gesture navigation.
- Light theme, dark theme, and system `font_scale 1.3` (default font scale 1.0).
- App: debug build of `ui/pass`, package `com.expensetracker`.

Every screen is captured in light, dark, and font 1.3 unless noted.

## Folders

| Folder | Files |
| --- | --- |
| `dashboard-screens/` | `dashboard_{light,dark,font1.3}.png`, `dashboard_categories_{light,dark,font1.3}.png` |
| `transaction-screens/` | `feed_*`, `filter_sheet_top_*`, `filter_sheet_bottom_*`, `invoice_setup_*` (l/d/1.3), `editor_{light,dark,font1.3}.png` |
| `settings-screens/` | `hub_*`, `parser_*`, `sms_*`, `sms_custom_*`, `notifications_*`, `status_*`, `data_*` (l/d/1.3) |
| `profiles-screens/` | `profiles_list_*`, `profile_detail_*`, `profile_editor_*`, `wallet_editor_*` (l/d/1.3), `wallet_editor_empty_light.png` (device check of the empty-override row) |
| `merchant-screens/` | `merchants_list_*`, `merchant_edit_*` (l/d/1.3) |
| `category-screens/` | `categories_list_*`, `category_form_*` (l/d/1.3), `category_delete_{light,font1.3}.png` |
| `review-screens/` | `review_queue_*`, `review_detail_*` (l/d/1.3) |
| `smoke.png` | `scripts/emulator-smoke.ps1 -Task ui-pass` launch capture |

The folder holds 76 PNGs: the 74 suite captures above, `smoke.png`, and one
device shot of the empty-override row.

`dashboard_dark.png` and `dashboard_categories_dark.png` are byte-identical: at
normal font the summary and category bands both fit one viewport, so the two
scroll anchors land on the same frame. They are both kept as anchors for the
other two shots.

## Large-font form captures

The full-screen forms hosted in a `Dialog` window (transaction editor, merchant
editor, category form, category delete) read `fontScale` from the activity
configuration, not from the test's `LocalDensity`. Their `*_font1.3.png` files
are captured in a second pass:

```powershell
adb -s emulator-5554 shell settings put system font_scale 1.3
adb -s emulator-5554 shell am instrument -w -e class `
  com.expensetracker.ui.transactions.TransactionEditorScreenshotTest#capturesLargeFont,`
  com.expensetracker.ui.merchants.MerchantsScreenshotTest#capturesMerchantEditorAtLargeFont,`
  com.expensetracker.ui.categories.CategoriesScreenshotTest#capturesCategoryDialogsAtLargeFont `
  com.expensetracker.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5554 shell settings put system font_scale 1.0
```

Those three tests are skipped by a normal connected run (JUnit assumption) so a
1.0 capture never overwrites the real 1.3 evidence. All other screenshots apply
the font scale from the test process directly.
