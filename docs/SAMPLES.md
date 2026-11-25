# Locked SMS Fixtures

These are the first four golden fixtures. They must remain passing after every phase.

## 1. CIB credit card — English

Sender: `CIB`

```text
Your credit card ending with#4017 was charged for EGP 87.21 at Flash Technolog on 25/11/26  at 11:02. Card available limit is EGP  160498.61. For more details, please visit https://cib.eg/mb
```

Expected:

- bank `CIB`, channel `CARD`, instrument `CREDIT_CARD`, last4 `4017`
- amount `8721` EGP
- direction `DEBIT`
- `occurredOn` `2026-11-25`, `occurredTime` `11:02`, precision `EXACT`
- merchant `Flash Technolog`
- category `SHOPPING` (low confidence)
- available limit `160498.61` ignored

## 2. CIB InstaPay — Arabic

Sender: `CIB`

```text
يرجى العلم انه تم تنفيذ تحويل لحظي بمبلغ 200.00 جم من حسابك المنتهي بـ ****3248 برقم مرجعي 5c762bc4 بتاريخ 19-11-2026 15:26 للمزيد، برجاء الاتصال بـ 19666
```

Expected:

- bank `CIB`, channel `INSTAPAY`, instrument `ACCOUNT`, last4 `3248`
- amount `20000` EGP (`جم` → EGP)
- direction `DEBIT`
- `occurredOn` `2026-11-19`, `occurredTime` `15:26`, precision `EXACT`
- merchant `null`
- category `TRANSFER`
- reference `5c762bc4`
- phone `19666` ignored

## 3. CIB debit card — Arabic

Sender: `CIB`

```text
تم خصم مبلغ  EUR 261.16 من بطاقة الخصم المباشر المنتهية بـ **4816 عند PAYPAL  SAMMELKARTE في 21/11/26 13:45 ، الرصيد المتاح 4912.19 USD
```

Expected:

- bank `CIB`, channel `CARD`, instrument `DEBIT_CARD`, last4 `4816`
- amount `26116` EUR — transaction currency is EUR
- direction `DEBIT`
- `occurredOn` `2026-11-21`, `occurredTime` `13:45`, precision `EXACT`
- merchant `PAYPAL SAMMELKARTE` (collapse double space)
- category `OTHER` (low confidence)
- available balance `4912.19 USD` ignored; do not change currency to USD

## 4. HSBC credit card — English

Sender: `HSBC`

```text
Your Credit Card ending with *** 9701 has been used for EGP 179.99 on 23/11/2026 at APPLE.COM/BILL. Your available limit is EGP 20462.52
```

Expected with fixture `receivedAt = 2026-11-23T14:15:00+02:00`:

- bank `HSBC`, channel `CARD`, instrument `CREDIT_CARD`, last4 `9701`
- amount `17999` EGP
- direction `DEBIT`
- `occurredOn` `2026-11-23`
- `occurredTime` `14:15` from SMS received time, precision `RECEIVED_TIME`
- merchant `APPLE.COM/BILL`
- category `SUBSCRIPTIONS`
- available limit `20462.52` ignored

## Synthetic variants

Use these to cover behavior without inventing real bank claims:

- Incoming InstaPay: replace `من حسابك` with `إلى حسابك`; expect `CREDIT`, category `TRANSFER`, same bank from sender.
- HSBC InstaPay: same InstaPay body sent from `HSBC`; expect bank `HSBC`, channel `INSTAPAY`.
- Unknown direction: remove both direction indicators; expect `UNKNOWN`.
- Unknown sender: same body from `OTHERBANK`; expect ignored.
- No date/time in body: expect `RECEIVED_TIMESTAMP`.
