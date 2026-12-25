# Cheqi Java SDK

Java SDK for resolving receipt recipients and issuing end-to-end encrypted Cheqi receipts and credit notes. It also provides client-encrypted receipt downloads, receipt-envelope decryption, integrity helpers, and store management.

The SDK preserves Cheqi's zero-knowledge boundary: receipt contents are supplied by the issuer, encrypted locally for each matched recipient, and submitted to Cheqi as ciphertext. The SDK does not calculate, enrich, or plaintext-assemble receipt values.

## Requirements

- Java 11 or newer
- Maven 3.6 or newer, or Gradle
- A Cheqi API key, or an OAuth access token with the required permissions

## Installation

Add version `3.4.0` with Maven:

```xml
<dependency>
    <groupId>io.cheqi</groupId>
    <artifactId>cheqi-sdk</artifactId>
    <version>3.4.0</version>
</dependency>
```

Or with Gradle:

```gradle
implementation 'io.cheqi:cheqi-sdk:3.4.0'
```

To build and install this branch locally:

```bash
./gradlew publishToMavenLocal
```

## Environments

| Environment | URL | Use |
| --- | --- | --- |
| `Environment.SANDBOX` | `https://sandbox.api.cheqi.io` | Development and testing |
| `Environment.PRODUCTION` | `https://api.cheqi.io` | Live production |

Use `customApiEndpoint(String)` for local or custom backend environments. If that environment also uses a custom customer-facing receipt download origin, configure it with `receiptDownloadBaseUrl(String)`.

## Initialize the SDK

With an API key:

```java
CheqiSDK sdk = CheqiSDK.builder()
    .apiEndpoint(Environment.SANDBOX)
    .apiKey("sk_test_...")
    .build();
```

With per-call OAuth access tokens:

```java
CheqiSDK sdk = CheqiSDK.builder()
    .apiEndpoint(Environment.SANDBOX)
    .build();
```

Do not put credentials or plaintext receipt contents in logs.

## Request Options and OAuth

Every API method has an overload that takes `RequestOptions` as its last argument. Use it to
act on behalf of a connected company with its OAuth access token, or to override the timeout
or retry count for a single call. Without an access token, the call uses the configured API key.

```java
RequestOptions options = RequestOptions.withAccessToken(accessToken);

ReceiptResult result = sdk.getReceiptService()
    .issueReceipt(identificationDetails, receiptPayload, storeId, options);
```

`RequestOptions.builder()` can also set `timeout` and `maxRetries` for a single call.

Company access tokens are short-lived and bound to one Grant, so an integration that serves
several companies holds one token per Grant. Request one with the client-credentials grant:

```java
OAuthTokenExchangeResponse token = sdk.getOAuthService().requestAccessToken(
    new ClientCredentialsTokenRequest()
        .clientId(clientId)
        .clientSecret(clientSecret)
        .grantId(grantId)
        .scope("receipt:issue"));

// token.getAccessToken(), token.getExpiresIn()
```

The SDK does not cache or refresh tokens. Store each token with its expiry in your own token
store, request a new one before it expires, and pass the current token with `RequestOptions`.

## Receipt Issuance

For digital receipts and credit notes, the SDK embeds the seller returned by Cheqi in `supplierParty` before encrypting each wallet or Direct copy. The matched seller replaces any seller supplied by the caller. When rebuilding a receipt from a recovered match, the SDK uses that match’s seller. Download fallback needs no seller lookup.

`ReceiptService.issueReceipt(...)` performs the current receipt flow:

1. Serialize the definitive `ReceiptPayload` once and validate it locally with the bundled Rust validator.
2. Resolve a delivery route from the supplied `IdentificationDetails`.
3. Encrypt the validated payload with the matched seller independently for every matched recipient.
4. Submit an `EncryptedReceiptEnvelope` containing only ciphertext.
5. Return a `ReceiptResult` describing the accepted receipt or the required fallback action.

Cheqi knows the routing metadata needed for recipient matching. It does not receive the plaintext `ReceiptPayload` on the digital route.

### Issue a card receipt

```java
import com.cheqi.sdk.CheqiSDK;
import com.cheqi.sdk.config.Environment;
import com.cheqi.sdk.models.Product;
import com.cheqi.sdk.models.ReceiptPayload;
import com.cheqi.sdk.models.Tax;
import com.cheqi.sdk.models.generated.CardDetails;
import com.cheqi.sdk.models.generated.IdentificationDetails;
import com.cheqi.sdk.models.generated.PaymentDetails;
import com.cheqi.sdk.models.generated.PaymentType;
import com.cheqi.sdk.models.generated.UnitCode;
import com.cheqi.sdk.models.generated.TaxCategoryCode;
import com.cheqi.sdk.receipt.ReceiptResult;

import java.time.OffsetDateTime;
import java.math.BigDecimal;

CheqiSDK sdk = CheqiSDK.builder()
    .apiEndpoint(Environment.SANDBOX)
    .apiKey("sk_test_...")
    .build();

IdentificationDetails identificationDetails = new IdentificationDetails()
    .paymentType(PaymentType.CARD_PAYMENT)
    .cardDetails(new CardDetails()
        .paymentAccountReference("PAR123456789")
        .cardProvider(CardDetails.CardProviderEnum.VISA)
        .lastFourDigits("4242"));

ReceiptPayload receiptPayload = ReceiptPayload.builder()
    .documentNumber("POS-2026-0001")
    .issueDate(OffsetDateTime.now())
    .currency("EUR")
    .receiptSubtotal("10.00")
    .totalBeforeTax("10.00")
    .totalTaxAmount("2.10")
    .totalAmount("12.10")
    .taxesApplied(true)
    .paymentDetails(new PaymentDetails()
        .paymentMeansCode("48")
        .description("Card payment")
        .cardProvider("VISA")
        .cardLastFour("4242")
        .merchantId("MID-123")
        .paymentTerminalId("TID-456")
        .paidAmount(new BigDecimal("12.10"))
        .amountDue(BigDecimal.ZERO)
        .roundingAmount(BigDecimal.ZERO))
    .addProduct(Product.builder()
        .name("Coffee beans")
        .brandName("Cheqi Coffee")
        .identifier("SKU-COFFEE-001")
        .quantity(1.0)
        .baseQuantity(1.0)
        .unitCode(UnitCode.C62)
        .unitPrice("10.00")
        .subtotal("10.00")
        .total("12.10")
        .addTax(Tax.builder().rate(21.0).type("VAT")
            .category(TaxCategoryCode.STANDARD)
            .taxableAmount("10.00").amount("2.10").build())
        .build())
    .addTax(Tax.builder()
        .rate(21.0)
        .type("VAT")
        .taxableAmount("10.00")
        .amount("2.10")
        .label("VAT 21%")
        .category(TaxCategoryCode.STANDARD)
        .build())
    .build();

ReceiptResult result = sdk.getReceiptService()
    .issueReceipt(identificationDetails, receiptPayload);

if (result.isAccepted()) {
    System.out.println("Receipt accepted: " + result.getCheqiReceiptId());
    System.out.println("Delivery route: " + result.getDeliveryRouteType());
} else if (result.isEmailReceiptRequired()) {
    // Generate the permitted email-fallback receipt and submit it explicitly.
} else if (result.isDownloadEnvelopeRequired()) {
    // Generate the final ReceiptEnvelope locally, then call completeDownloadFallback(...).
}
```

On behalf of a connected company:

```java
ReceiptResult result = sdk.getReceiptService()
    .issueReceipt(identificationDetails, receiptPayload, RequestOptions.withAccessToken(accessToken));
```

To associate the receipt with a store, use the overload accepting `storeId`:

```java
ReceiptResult result = sdk.getReceiptService()
    .issueReceipt(identificationDetails, receiptPayload, storeId, RequestOptions.withAccessToken(accessToken));
```

### Send an unpaid invoice

An unpaid invoice is a normal receipt with an amount still due. The buyer approves you once through Cheqi OAuth with the `invoice:send` scope. Exchanging the authorization code returns `invoice_grant_id`. Store it and use it, without other identifiers, for every invoice to that buyer.

```java
ReceiptResult invoice = sdk.getReceiptService().issueReceipt(
    new IdentificationDetails().invoiceGrantId(invoiceGrantId), receiptPayload);
```

Set these payment details:

- `paidAmount` and `amountDue`: what was paid and what is still due.
- `paymentMeansCode` `58` (SEPA transfer) or `30` (bank transfer), with your IBAN in `accountIdentifier`.
- `dueDate`, and `paymentTerms` for extra conditions.
- `paymentUrl`: an optional HTTPS payment link. Buyers see it alongside your IBAN.

Issuance fails with a customer-not-found error if the buyer withdrew approval or has no wallet or app that can receive invoices.

When you have received the full payment, confirm it so the buyer sees the invoice as paid. Do not send a second receipt. Both calls are safe to repeat.

```java
sdk.getInvoiceService().confirmPayment(invoice.getCheqiReceiptId(), LocalDate.of(2027, 1, 28));

// After a reversal or a mistake:
sdk.getInvoiceService().withdrawPayment(invoice.getCheqiReceiptId());
```

### Supplying definitive receipt values

`ReceiptPayload` is the issuer's definitive generation input. The SDK leaves the caller’s object unchanged and does not calculate totals, taxes, payment details, or jurisdictional values.

- Supply `taxesApplied` explicitly.
- Ensure totals and line values are internally consistent before calling the SDK.
- Put issuer-supplied payment presentation data in `ReceiptPayload.paymentDetails`.
- Use `IdentificationDetails` for recipient resolution and payment context. Matching data is not copied into `paymentDetails`.

`paymentDetails` remains inside the encrypted receipt body on the digital route. New receipts must state `paidAmount`, `amountDue` and `roundingAmount`, including zero when applicable. Supply a VAT breakdown and one explicit VAT category and amount per line, including zero tax. Receipt-level discounts/charges require their corresponding stated totals. Missing facts stop issuance locally; matching metadata is never used to fill them in.

### Local payload validation

The JAR bundles the Rust WASM validator and its SHA-256/provenance manifest. Chicory compiles the pinned module to Java bytecode when the SDK is built. Consumers need only Java 11 and the SDK's normal Maven dependencies; there is no Rust installation, native library, runtime compiler or validator download.

Required fields and field limits are defined by the backend contract and carried into the generated models as Bean Validation annotations such as `@NotNull`, `@Size` and `@Pattern`. Update them through `make fetch-spec` and `make generate`. Annotations describe individual fields; the automatic payload validator also checks conditional requirements and whether amounts agree. Some nested fields remain optional in the shared models to support older received receipts, but are required when issuing a new receipt as described above.

Validation runs automatically for issuance, recovery, download issuance and local envelope generation, before the corresponding matching/encryption/submission. The SDK serializes BigDecimal amounts as exact decimal strings, preserving their values and scale. Both digital copies and fallback use the validated snapshot even if the caller subsequently mutates the payload.

```java
try {
    sdk.getReceiptService().issueReceipt(identificationDetails, receiptPayload);
} catch (com.cheqi.sdk.exceptions.CheqiSDKException error) {
    if (error.getValidationReport() != null) {
        error.getValidationReport().getIssues().forEach(issue ->
            System.out.println(issue.getRuleId() + " — " + issue.getPath() + ": " + issue.getMessage()));
    }
    throw error;
}
```

For an explicit preflight without matching or encryption:

```java
var report = sdk.getReceiptService().validate(receiptPayload);
if (!report.isValid()) {
    report.getIssues().forEach(issue ->
        System.out.println(issue.getRuleId() + " — " + issue.getPath() + ": " + issue.getMessage()));
}
```

`validate` returns a report for both valid and invalid receipt data without issuing a receipt or changing the payload. Null payloads, serialization errors and validator failures throw `CheqiSDKException`.

A successful report has `completeDocument: false`: the wallet still validates resolved party context and the finished EN XML. A missing/corrupt validator or runtime failure stops issuance with `CONFIGURATION_ERROR`. Validation exceptions include every detected rule, field and explanation in both the message and structured report. Serialization and runtime failures preserve their underlying causes for local diagnostics. These errors are returned to the caller, not submitted to Cheqi.

Run the offline example against the actual packaged JAR:

```sh
./scripts/run-validation-demo.sh
```

It checks a valid synthetic receipt, then deliberately omits amount due and rounding and calls normal issuance. Both findings are returned before any API request. See [validator provenance and updates](docs/receipt-validator.md).

### Embedded barcodes

Barcodes and QR codes may be added to the receipt or individual product lines:

```java
Product product = Product.builder()
    .name("Event ticket")
    .identifier("TICKET-001")
    .quantity(1.0)
    .baseQuantity(1.0)
    .unitCode(UnitCode.C62)
    .unitPrice("25.00")
    .subtotal("25.00")
    .total("25.00")
    .addQrCode("https://example.com/tickets/TICKET-001", "Ticket")
    .build();

ReceiptPayload receiptPayload = ReceiptPayload.builder()
    .documentNumber("POS-2026-0002")
    .issueDate(OffsetDateTime.now())
    .currency("EUR")
    .receiptSubtotal("25.00")
    .totalBeforeTax("25.00")
    .totalTaxAmount("0.00")
    .totalAmount("25.00")
    .taxesApplied(false)
    .addProduct(product)
    .addQrCode("https://example.com/returns/POS-2026-0001", "Return code")
    .build();
```

## Delivery Routes and Fallbacks

The backend selects one of three routes:

- `DIGITAL`: the SDK encrypts the payload for every matched recipient and submits it immediately.
- `DOWNLOAD_FALLBACK`: the SDK creates a client-encrypted download when enough local payment context is available, or asks the caller for a final `ReceiptEnvelope`.
- `EMAIL_FALLBACK`: the SDK returns `isEmailReceiptRequired()`. Email delivery is not performed automatically by `issueReceipt`.

Use `ReceiptResult.getState()` to decide whether checkout has submitted digitally or needs background recovery. `getDeliveryRouteType()` still describes the selected route. A successful resolution with `routeFound: false` continues to throw `CUSTOMER_NOT_FOUND`; it does not bypass the configured routing policy.

### Client-encrypted download fallback

When `IdentificationDetails.paymentType` is present and the backend selects `DOWNLOAD_FALLBACK`, `issueReceipt` completes the route automatically. The SDK:

1. Serializes the definitive `ReceiptPayload` into the `RECEIPT_PAYLOAD` document of a version 2 `ReceiptEnvelope`, with locally supplied `IdentificationDetails` in a separate document.
2. Calculates a deterministic hash of the payload document.
3. Generates a random AES-256-GCM content key and download ID.
4. Uploads only the ciphertext, download ID, and hash.
5. Returns a URL whose fragment contains the content key through `ReceiptResult.getDownloadUrl()`.

The URL fragment is never sent to Cheqi. Anyone who receives the complete URL can decrypt the receipt, so deliver it through an appropriate customer-facing channel.

For an explicit customer-without-Cheqi flow, skip recipient matching:

```java
ReceiptResult result = sdk.getReceiptService().issueDownloadReceipt(
    new IdentificationDetails().paymentType(PaymentType.CASH),
    receiptPayload,
    RequestOptions.withAccessToken(accessToken)
);

String downloadUrl = result.getDownloadUrl();
```

If `issueReceipt` returns `isDownloadEnvelopeRequired()`, generate the final envelope locally and complete the route:

```java
ReceiptResult completed = sdk.getReceiptService().completeDownloadFallback(
    result,
    receiptEnvelope,
    templateHash,
    RequestOptions.withAccessToken(accessToken)
);
```

## Checkout outcomes and background recovery

`issueReceipt(...)` returns the existing `ReceiptResult` with additional fields:
`state`, `submission`, `retryable`, `retryAfterSeconds`, and `preparedDownload`.

- `DIGITAL_SUBMITTED`: the backend accepted the digital submission; `getSubmission()` contains its acknowledgement. This does not mean every device has completed generation.
- `DIGITAL_PENDING`: matching succeeded, but submission timed out, became unavailable, or returned `IN_PROGRESS`. Retain `getMatchId()`, the definitive receipt payload and store id, and `getPreparedDownload()`. Display `getDownloadUrl()` immediately after persisting the prepared download.
- `DOWNLOAD_FALLBACK`: the backend selected its download route, or Cheqi could not be reached before matching completed. An offline result has no match id. A prepared download with `isRetryable() == true` still needs uploading.
- `EMAIL_FALLBACK`: the existing explicit email route; `isEmailReceiptRequired()` remains available.

The existing HTTP retry policy (`maxRetries`) is unchanged. These tools do not introduce polling, scheduling, background workers, or persistence. Partners choose when to call `getMatch`, `resumeReceipt`, and download upload, and own their recovery architecture. `retryable` and `retryAfterSeconds` are informational only.

```java
ReceiptResult result = sdk.getReceiptService().issueReceipt(
        identificationDetails, receiptPayload, storeId);

if (result.getState() == ReceiptIssueState.DIGITAL_PENDING) {
    // Persist matchId, receiptPayload, storeId, and preparedDownload in your application.
    String qrUrl = result.getDownloadUrl();

    // In a background worker, upload the same encrypted fallback (no matching identifiers).
    sdk.getReceiptService().uploadPreparedDownload(result.getPreparedDownload());

    // Make one digital recovery attempt; honor retryAfterSeconds when present.
    ReceiptResult resumed = sdk.getReceiptService().resumeReceipt(
            result.getMatchId(), receiptPayload, storeId);
}
```

`getMatch(String matchId)` exposes the generated `MatchStatusResponse` directly.
`resumeReceipt` recovers `SUBMITTED` without encrypting or resubmitting, obtains original
recipient keys for `MATCHED`, and returns pending for `IN_PROGRESS` or transient failures.
All operations have `RequestOptions` overloads for delegated access tokens. Match ids are opaque strings, not UUIDs.

An expired unsubmitted match throws `MATCH_EXPIRED` (HTTP 410); an absent or unauthorized
match throws the API's 404 error. Authentication, invalid payloads, invalid responses,
and other permanent failures remain SDK exceptions with API status/code/correlation details.

Persist `PreparedReceiptDownload` using its Jackson-compatible fields and reuse it for
every upload retry. It contains the original URL, download id, ciphertext and hash;
the AES key stays in the URL fragment. Locally prepared recovery downloads contain the
definitive receipt payload only and do not copy the original identification details.
Recovery results from `resumeReceipt` do not create a new QR: keep the original URL and
prepared download even after digital submission succeeds or the match expires.
`isRetryable()` on that result describes whether another digital recovery attempt is possible;
download-upload recovery is tracked separately by the integration.

The protocol is documented in [the retry flow diagram](docs/receipt-retry.mmd).
The generated submission union uses a small native template override to emit an interface;
the handwritten HTTP client distinguishes submission acknowledgements from `IN_PROGRESS`
using the response's `state` field. Run `make generate` normally after spec updates.

## Lower-Level Operations

Use the service APIs when you need to control matching, encryption, or submission separately:

```java
RecipientResolutionResponse resolution = sdk.getMatchingService()
    .matchCustomer(identificationDetails, options);

EncryptedReceiptPayload delivery = sdk.getEncryptionService()
    .encryptReceiptForRecipient(receiptPayloadJson, resolution.getRecipients().get(0));

ReceiptSubmissionResponse response = sdk.getReceiptService()
    .submitEncryptedReceipt(encryptedReceiptEnvelope, options);
```

The caller is responsible for validating the selected route, encrypting for every owner device, and preserving the same definitive plaintext across those device encryptions.

## Credit Notes

Credit notes use the same recipient-resolution and per-device encryption model. The caller supplies the definitive credit-note payload and the parent Cheqi receipt ID:

```java
CreditNoteResult result = sdk.getCreditNoteService().issueCreditNote(
    identificationDetails,
    parentCheqiReceiptId,
    creditNotePayload,
    RequestOptions.withAccessToken(accessToken)
);
```

The SDK serializes the supplied credit-note payload without calculations and submits it through the separate encrypted credit-note endpoint.

### Customer return requests

Customer return requests are separate from definitive merchant-issued credit notes. The encrypted
`CreditNoteInitiationRequest` identifies both the Cheqi receipt and the merchant's own receipt, and
contains one or more per-product return entries. Each entry uses the product identifier supplied on
the original receipt, a decimal quantity, a reason code, and an optional explanation. Multiple
entries may reference the same product when different quantities have different reasons.

The request is only the customer's requested outcome. The merchant remains responsible for
validating eligibility and remaining quantity, accepting or rejecting each entry, calculating the
actual refund and taxes, and issuing the definitive credit note. Call `validate()` after
deserializing a request; the builder validates automatically. Cheqi cannot perform this plaintext
validation because the request is encrypted for the issuer. Receiving merchants can use
`DecryptionService.decryptCreditNoteInitiationRequest(...)` to decrypt, deserialize, and validate
the typed request in one step. The method accepts both
`WebhookCreditNoteInitiationRequest` from `data.creditNoteInitiationRequest` and
`EncryptedCreditNoteInitiationRequestResponse` returned by the polling endpoint.

## Receipt Decryption

A recipient can decrypt a complete receipt envelope with the corresponding private key. Pass an
`EncryptedReceiptDeliveryResponse` returned by the polling endpoint, or the
`WebhookReceiptEnvelope` found under `data.encryptedReceipt` or `data.encryptedCreditNote`:

```java
ReceiptEnvelope receiptEnvelope = sdk.getDecryptionService()
    .decryptReceipt(encryptedReceiptDelivery, privateKeyBase64);
```

The decrypted payload is already a complete `ReceiptEnvelope`; there is no backend-context merge step in this SDK.

## Verification

The SDK includes deterministic hashing helpers for receipt integrity checks:

```java
String hash = sdk.getVerificationService()
    .calculateCheqiReceiptHash(cheqiReceiptJson);
```

## Store Management

Store operations require an OAuth access token with the relevant store permissions:

```java
RequestOptions options = RequestOptions.withAccessToken(accessToken);

StoreDTO store = sdk.getStoreService()
    .createStore(companyId, createStoreRequest, options);

List<StoreDTO> stores = sdk.getStoreService()
    .getStores(companyId, options);

StoreDTO updated = sdk.getStoreService()
    .updateStore(companyId, storeId, updateStoreRequest, options);
```

## Error Handling

High-level receipt and credit-note methods throw `CheqiSDKException`. Direct HTTP client methods throw `CheqiApiException`.

```java
try {
    ReceiptResult result = sdk.getReceiptService()
        .issueReceipt(identificationDetails, receiptPayload, options);
} catch (CheqiSDKException exception) {
    System.err.println(exception.getMessage());
    System.err.println("Error code: " + exception.getErrorCode());
    if (exception.hasCorrelationId()) {
        System.err.println("Correlation ID: " + exception.getCorrelationId());
    }
}
```

## Development

Run the tests:

```bash
./gradlew test
```

Or with Maven:

```bash
mvn test
```

Build the SDK:

```bash
./gradlew build
```

Regenerate the OpenAPI models after updating `openapi.yaml`:

```bash
make generate
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for contribution guidelines and [SECURITY.md](SECURITY.md) for vulnerability reporting.

For low-level control, use `generateEncryptedReceiptEnvelope(match, receiptPayload, storeId)`
with either generated `RecipientResolutionResponse` or `MatchStatusResponse`, then call
`submitEncryptedReceipt(envelope)`. Envelope generation is local and performs no HTTP requests.
An empty or malformed successful digital submission acknowledgement is ambiguous:
`issueReceipt` returns `DIGITAL_PENDING`, preserving the match id and prepared QR fallback.
`resumeReceipt` returns `DIGITAL_EXPIRED` (not accepted, `retryable=false`) when an unsubmitted
match has expired, including expiry between retrieval and submission. Keep any previously
prepared download separately; expiry cannot revive the digital match.

## Credit notes in the web wallet

For the web wallet, issue the credit note through an ordinary encrypted receipt
link. Include its own `documentNumber`, the original invoice's exact number in
`originatorDocumentReference`, and the normal `taxesApplied` boolean. The helper
also accepts the existing generation wrapper with `taxesApplied` at its root and
`creditNoteTemplateRequest` as its body. Amounts are preserved without calculations.

The reference stays inside the ciphertext. There is no backend invoice lookup,
reference hash, parent Cheqi ID or encrypted parent-link field. Once the customer
opens the credit note's link, the wallet matches the decrypted reference to one
local invoice with that exact document number from the same issuer. If no unique
invoice is available, the note remains visible on its own and can link later.
The original invoice is unchanged, and both documents support ordinary PDF/XML
export and independent removal.

Preparation is local and reuses the existing `PreparedReceiptDownload` result and
backend-generated envelope/upload models. Persist it before upload; retry the same
prepared ciphertext after uncertain outcomes. For a custom receipt host, supply
`baseUrl` (`base_url` in Python) to preparation. The browser needs the updated
credit-note envelope support; no new backend routing endpoint or migration is needed.

```java
var prepared = sdk.getCreditNoteService().prepareDownload(creditNotePayload);
// Persist prepared and show prepared.getDownloadUrl() as the normal receipt link/QR.
sdk.getReceiptService().uploadPreparedDownload(prepared);
```
