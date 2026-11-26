# Validation — v6 Profiles + Merchants E2E

Status: **complete**.

- Integration branch: `v6/integration`
- Final implementation merge: `28618ce`
- Device: `emulator-5554` / `expenses_api34` (API 34)
- Evidence directory: `docs/validation/v6-final/`

## Final gates

| Command | Result |
| --- | --- |
| `scripts/build.ps1` | PASS |
| `:app:testDebugUnitTest --no-daemon` | PASS |
| `:app:connectedDebugAndroidTest --no-daemon` (`ANDROID_SERIAL=emulator-5554`) | PASS — 118 tests, 1 skipped (local model not downloaded), 0 failed |
| `scripts/emulator-smoke.ps1 -Task v6-final` | PASS |

The Gradle wrapper inherited the daemon handle on the first `build.ps1` run after
printing `BUILD SUCCESSFUL`; the wrapper was stopped and the remaining gates were
run with `--no-daemon`, as recorded by T06.

## Locked fixtures

`FixtureParsingTest` and the ingestion/review suites remained green in the final
unit run. The four locked CIB/HSBC fixtures still assert their exact amount,
currency, date/time, direction, merchant, category mapping, and last-4.

## Device E2E scenario

1. Fresh install → Settings hub shows nine destinations and both **Profiles** and
   **Merchants**.
2. Profiles shows Cash, CIB, HSBC, and the Unassigned summary.
3. Created a **Mobile wallet** profile `Vodafone Cash` with global sender `VODA`.
4. Added wallet `Everyday wallet` with override sender `VODA-VIP`.
5. Sent an SMS from `VODA-VIP`; the transaction landed on `Everyday wallet`
   (override route), and the merchant `Carrefour` was auto-created.
6. Opened Settings → Merchants, set alias `Carrefour Groceries` and category
   `Groceries`.
7. Sent a second SMS from the same merchant; the feed shows `Carrefour Groceries`
   and category `Groceries` automatically. The earlier row keeps its original
   category, as designed.
8. Verified no `FATAL EXCEPTION` and no raw SMS body in logcat.
9. Captured Profiles and Merchants in light, dark, and font scale 1.3.

The synthetic SMS used for routing was not a locked bank template; this scenario
validates profile routing, merchant creation, alias display, and category
precedence, not template amount extraction. The second synthetic message parsed
`EGP 50.00` correctly.

## Screenshots

| Surface | File |
| --- | --- |
| Settings hub | `v6-final/settings_hub_light.png` |
| Profiles list (light) | `v6-final/profiles_list_light.png` |
| Profiles list (dark) | `v6-final/profiles_list_dark.png` |
| Profiles list (font 1.3) | `v6-final/profiles_list_font1.3.png` |
| Merchants list (light) | `v6-final/merchants_list_light.png` |
| Merchants edited (light) | `v6-final/merchants_edited_light.png` |
| Merchants list (dark) | `v6-final/merchants_list_dark.png` |
| Merchants list (font 1.3) | `v6-final/merchants_list_font1.3.png` |
| Transaction with merchant alias/category | `v6-final/transaction_category_alias_light.png` |
| Smoke | `v6-final/smoke.png` |

## Privacy / safety

- `rg` found no remaining `Banks & profiles`, `BANKS_PROFILES`,
  `screen_banks_profiles`, or `settings_item_banks_profiles` in main sources or
  `DESIGN.md`/`AGENTS.md`.
- Logcat contained no raw SMS body and no `FATAL EXCEPTION`.
- Profile groups, sender overrides, merchant aliases, and merchant categories are
  local-only and are not added to the sync payload.
- No secrets, tokens, model files, or `local.properties` were committed.

## Task evidence

- `docs/validation/v6-T01.md` — schema v4, migration, core seams
- `docs/validation/v6-T02.md` — two-level Profiles services/UI
- `docs/validation/v6-T03.md` — sender routing and wallet resolution
- `docs/validation/v6-T04.md` — merchant write path and feed alias
- `docs/validation/v6-T05.md` — Merchants UI
- `docs/validation/v6-T06.md` — Settings wiring and design system
- `docs/validation/v6-baseline/` — baseline gate
