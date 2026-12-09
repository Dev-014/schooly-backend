# School payment settings

New online student fee orders use the active school’s Razorpay merchant connection. Schools without a verified connection can still use offline payments. Schooly subscription orders use the platform configuration. Orders created before BYOG stay on the old platform verification and webhook routes.

The deployment chooses `SCHOOLY_BYOG_MODE=LIVE` or `TEST`. Use Test mode on staging with a separate database. Store a persistent random 32-byte key, encoded in Base64, in the deployment’s secrets store as `SCHOOLY_BYOG_ENCRYPTION_KEY`. Back it up independently of the database. Losing this key makes saved gateway secrets unreadable. Replacing it requires re-encrypting existing records. Only the application runtime should have routine access to this key.

School administrators can open **Settings → Payment Settings** and save the Key ID, Key Secret and a separate webhook secret. Only grant Manage Payment Settings to staff authorized to change the merchant used for school fees. Select Razorpay auto-capture. Configure the displayed webhook URL in the matching dashboard mode with the same webhook secret and subscribe to `payment.captured`. If the frontend uses a proxy, the displayed public URL must forward the original request body and signature header. Trigger a captured payment event for this merchant, such as from a Razorpay-hosted Payment Link in the selected mode, then refresh Payment Settings. A validated event and a Razorpay API confirmation activate the connection. The existing connection stays active while a replacement is pending.

## Sidebar after deployment

V204 installs the View Payment Settings and Manage Payment Settings permissions and grants both to the built-in School Admin role. Existing sessions must sign out and sign back in to load the new grants. A school can see Payment Settings before it connects Razorpay. For a custom role, grant View Payment Settings to display the page or Manage Payment Settings to allow editing.

## Manmandir import

Manmandir and Schooly can initially share a Razorpay merchant. Both verifiers require the order stored for their own payment flow before they accept a capture. Use rotated API credentials and retain the same approved merchant and settlement destination. Set `SCHOOLY_BYOG_IMPORT_ENABLED=true`, `SCHOOLY_BYOG_IMPORT_SCHOOL_ID` and `SCHOOLY_BYOG_IMPORT_SCHOOL_CODE` from the verified Manmandir school record. In the currently configured Schooly database that record is Man Mandir, ID `1000`, code `man`. Confirm those values against the target database before enabling the importer. Provide a fresh `SCHOOLY_BYOG_IMPORT_WEBHOOK_SECRET` for its dedicated webhook. The importer checks the ID and code together, validates the platform API credentials with a read-only Razorpay request, and stages the school connection. It never overwrites an existing connection for that environment. Turn off the import flag after the first successful start.

Keep the platform webhook configured separately for pre-cutover payments. Keep a retired school webhook URL and valid merchant API access until pending orders under that credential have reconciled. Coordinate rotation with the merchant so old pending orders can be processed before revoking the old API key. Never set import variables in source control or share their secret values in issue reports.

## Cutover checks

- In staging, connect two Razorpay Test merchants. Pay a parent fee and a student fee, including a payment completed with the browser closed. Confirm the correct school, selected dues and one receipt per payment.
- Complete a Schooly subscription and confirm it does not change a student fee. Check that a school without a confirmed connection cannot create an online order.
- Check Razorpay webhook delivery logs for non-2xx responses. In Schooly, review older `PENDING` payments and `SUCCESS` payments with an unallocated balance. The latter can occur if selected dues were paid another way after checkout began.

## Local concurrency check

Run `SCHOOL_BYOG_TEST_JDBC=jdbc:postgresql://127.0.0.1:<port>/schooly_byog_test ./mvnw -Dtest=SchoolPaymentPostgresTest test` against a disposable local database owned by `byog_test`. The test starts two overlapping transactions, observes the checkout callback waiting on the payment row, then checks that settlement produced one allocation. Razorpay responses are simulated in this test. It also checks that a failed notification for a stale recipient cannot roll back a captured payment.
