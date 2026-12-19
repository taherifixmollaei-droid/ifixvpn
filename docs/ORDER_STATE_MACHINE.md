# سفارش‌ها — state machine

```
pending ──approve/fulfill──► paid (license issued or renewed)
   │
   ├──reject──► rejected
   │
   └──expire──► expired ──(tracking/approve ممکن)──► paid | rejected
```

| وضعیت | معنی |
|--------|------|
| pending | منتظر پرداخت/تأیید ادمین |
| paid | پرداخت شده و لایسنس صادر/تمدید شده |
| rejected | رد شده |
| expired | مهلت پرداخت گذشته |

## Idempotency
`POST /admin/api/orders/:id/approve` از `ifix_fulfill_order` استفاده می‌کند. تکرار approve روی سفارش `paid` باید `already_paid` برگرداند و لایسنس دوم نسازد.
