# spring-ton

[![Maven Central](https://img.shields.io/maven-central/v/io.github.sparkyofficial-ops/ton-spring-boot-starter)](https://central.sonatype.com/artifact/io.github.sparkyofficial-ops/ton-spring-boot-starter)
[![CI](https://github.com/SparkyOfficial-ops/spring-ton/actions/workflows/ci.yml/badge.svg)](https://github.com/SparkyOfficial-ops/spring-ton/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/SparkyOfficial-ops/spring-ton/graph/badge.svg)](https://codecov.io/gh/SparkyOfficial-ops/spring-ton)
[![Release](https://img.shields.io/github/v/release/SparkyOfficial-ops/spring-ton)](https://github.com/SparkyOfficial-ops/spring-ton/releases)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-sparkyofficial-FFDD00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/sparkyofficial)

Spring Boot starter for accepting TON and USDT (Tether on TON) directly into your own wallet, without a payment processor or custodian.

Documentation and examples: [sparkyofficial-ops.github.io/spring-ton](https://sparkyofficial-ops.github.io/spring-ton)

Add the Maven Central dependency, configure three properties in `application.yml`, and listen for a standard Spring `ApplicationEvent`. The starter generates payment memos, wallet links, and QR codes, then watches your wallet via TonAPI and settles invoices when matching transfers arrive.

## Requirements

- Java 17 or newer
- Spring Boot 3.2 or newer

## Installation

`ton-spring-boot-starter` is published on Maven Central. No extra repository block is required.

### Maven

```xml
<dependency>
    <groupId>io.github.sparkyofficial-ops</groupId>
    <artifactId>ton-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

### Gradle (Groovy DSL)

```groovy
dependencies {
    implementation 'io.github.sparkyofficial-ops:ton-spring-boot-starter:0.1.0'
}
```

### Gradle (Kotlin DSL)

```kotlin
dependencies {
    implementation("io.github.sparkyofficial-ops:ton-spring-boot-starter:0.1.0")
}
```

### Build from source

To build and install the starter into your local Maven repository:

```bash
mvn -pl ton-spring-boot-starter -am install
```

## Configuration

### Minimal setup

```yaml
ton:
  merchant-wallet: "UQ..."   # wallet that receives payments
  api-key: "your-tonapi-token"
  accepted-assets: [ TON, USDT ]
```

Create an API key at [Tonconsole](https://tonconsole.com). An empty `api-key` works for low-volume testing, though TonAPI rate limits apply quickly without one.

Keep credentials out of source control by reading them from environment variables:

```yaml
ton:
  merchant-wallet: ${TON_MERCHANT_WALLET}
  api-key: ${TON_API_KEY}
  accepted-assets: [ TON, USDT ]
```

### Full property reference

```yaml
ton:
  # Required
  merchant-wallet: ${TON_MERCHANT_WALLET}
  api-key: ${TON_API_KEY}
  accepted-assets: [ TON, USDT ]

  # Network and TonAPI
  network: mainnet             # mainnet | testnet
  api-base-url: ""             # optional custom TonAPI base URL
  usdt-master: ""              # optional custom USDT jetton master address

  # Listener
  listener: poll               # poll | websocket
  poll-interval: 5s            # minimum enforced: 1s
  listener-enabled: true       # set false in tests or invoice-only nodes

  # Invoice lifecycle
  invoice-ttl: 30m             # how long an invoice remains PENDING
  expiry-grace: 3m             # late-payment acceptance window after invoice-ttl
  startup-lookback: 24h        # wallet history window scanned on startup
  clock-skew: 2m               # tolerated chain-time skew before invoice creation
  accept-overpayment: false    # true settles transfers larger than the invoice amount

  # Storage and retention
  repository: auto             # auto | memory | jdbc
  invoice-retention-days: 90   # unpaid expired invoice cleanup (0 disables archival)
```

In `websocket` mode, TonAPI wakes the payment check as soon as a transaction appears on the merchant wallet. Scheduled polling stays active alongside the WebSocket so a dropped connection does not miss a payment. `websocket` mode requires a valid `ton.api-key`; without one, TonAPI rejects the WebSocket handshake with HTTP 401 while polling continues running.

On `testnet`, the default USDT jetton master is `kQD0GKBM8ZbryVk2aESmzfU6b9b_8era_IkvBSELujFZPsyy`. Set `ton.usdt-master` to override it.

## Creating an invoice

Inject `TonPaymentService` and call `createInvoice`:

```java
import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.TonPaymentService;

import java.math.BigDecimal;

Invoice invoice = tonPaymentService.createInvoice(
        new BigDecimal("15.00"), Currency.USDT, "order_777");

String memo = invoice.getMemo();             // pay-a1b2c3d4e5
String link = invoice.getPaymentLink();      // ton://transfer/...
String tonkeeper = invoice.getTonkeeperLink();
byte[] qrPng = invoice.getQrPng();           // raw PNG bytes
String qrDataUri = invoice.getQrDataUri();   // data:image/png;base64,...
```

The payer sends the exact amount to `merchant-wallet` with `memo` as the transfer comment. For USDT, the payment link includes the official jetton master, the amount in base units (6 decimal places), and the memo. For TON, the amount is encoded in nanoTON (9 decimal places).

Calling `createInvoice` again with the same `orderId` while the invoice is still payable returns the existing invoice. Calling it with a different amount or currency, or after the order is already paid, throws `TonPaymentException`.

`invoice.getStatus()` transitions from `PENDING` to `EXPIRED` immediately after `invoice-ttl`. During `expiry-grace` (3 minutes by default), `createInvoice` for the same `orderId` still returns that invoice so a transfer already broadcast by the wallet can settle. Hide the payment button in your UI when status is `EXPIRED`; a transfer already in flight still completes the order during the grace window.

## Handling payments

Listen for `TonPaymentSuccessEvent` using `@EventListener`:

```java
import dev.springton.TonPaymentSuccessEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class OrderPaymentListener {

    @EventListener
    public void onPaymentSuccess(TonPaymentSuccessEvent event) {
        String orderId = event.getOrderId();
        String txHash = event.getTxHash();
        String sender = event.getSenderAddress();
        boolean late = event.isLate();

        // Fulfill the order. This event is published once per invoice.
    }
}
```

`TonPaymentSuccessEvent` exposes `getOrderId()`, `getAmount()`, `getCurrency()`, `getTxHash()`, `getEventId()`, `getSenderAddress()`, `getPaidAt()`, `getInvoice()`, and `isLate()`. `isLate()` is `true` when the transfer was indexed after `invoice-ttl` but within `expiry-grace`.

Keep your listener idempotent by `orderId`. If the listener throws an exception, the event is not redelivered, even though funds have already arrived in the wallet.

## Payment verification rules

Anyone can deploy a jetton with the symbol "USDT" on TON. Before publishing `TonPaymentSuccessEvent`, the starter requires all of the following conditions:

- The transfer comment matches the `memo` of an open invoice.
- The recipient matches `ton.merchant-wallet`.
- The transfer amount equals the invoice amount (or is greater when `ton.accept-overpayment` is `true`).
- For USDT, the jetton master matches the official Tether contract (`EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs` on mainnet, or the configured testnet/custom master).
- The recipient's jetton wallet matches the address returned by `get_wallet_address` from the official master for `merchant-wallet`.
- The jetton uses 6 decimals.
- The TonAPI event is finalized (`in_progress = false`), has status `ok`, and is not flagged as scam.
- The invoice is unpaid and the transfer timestamp falls within `[createdAt - clockSkew, expiresAt + expiryGrace]`.

Underpayments, spoofed jettons, wrong jetton wallets, and TON transfers sent against a USDT invoice are ignored. If TonAPI has not yet resolved the merchant's jetton wallet address, USDT transfers are neither accepted nor skipped, and will be rechecked on the next poll.

## Storage and persistence

When a `DataSource` bean is present in the application context, the starter stores invoices in the `ton_invoice` table via JDBC (`JdbcInvoiceRepository`). After a restart, the listener reloads open invoices and scans `startup-lookback` (24 hours by default) to catch payments received during downtime. Without a `DataSource`, invoices are held in memory (`InMemoryInvoiceRepository`) and lost on restart.

You can select the storage mode explicitly:

```yaml
ton:
  repository: auto    # auto | memory | jdbc
```

Setting `ton.repository: jdbc` without a `DataSource` fails startup.

### Automatic cleanup

Unpaid expired invoices older than `ton.invoice-retention-days` (90 days by default) are deleted automatically by `InvoiceArchivalService`. Paid invoices are retained for audit history. Set `ton.invoice-retention-days: 0` to disable automatic cleanup.

### Custom repository

Register your own `InvoiceRepository` bean to replace both built-in stores. It is called from both request threads and the background payment listener, so your implementation must be thread-safe:

```java
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository {
    void save(Invoice invoice);
    Optional<Invoice> findByMemo(String memo);
    List<Invoice> findByOrderId(String orderId);
    boolean memoExists(String memo);
    boolean markPaid(Invoice invoice, String txHash, String eventId, String senderAddress, Instant paidAt);
    int deleteExpiredBefore(Instant cutoff);
}
```

## Running the demo app

The `examples/demo` module provides a web page that creates invoices, displays QR codes, and polls payment status, backed by an H2 file database at `examples/demo/data/invoices`.

### Linux / macOS

```bash
export TON_MERCHANT_WALLET="UQ..."
export TON_API_KEY="..."
mvn -pl ton-spring-boot-starter -am install -DskipTests
mvn -pl examples/demo spring-boot:run
```

### Windows (PowerShell)

```powershell
$env:TON_MERCHANT_WALLET = "UQ..."
$env:TON_API_KEY = "..."
mvn -pl ton-spring-boot-starter -am install -DskipTests
mvn -pl examples/demo spring-boot:run
```

Open http://localhost:8080 after startup.

## Production guide

### 1. API key and listener mode

Create a dedicated TonAPI key at [tonconsole.com](https://tonconsole.com) and pass it via `TON_API_KEY`. Unauthenticated requests hit TonAPI rate limits quickly and cannot open the WebSocket stream (`HTTP 401`). For fast settlement (typically 2 to 5 seconds after broadcast), set `ton.listener: websocket` and keep `ton.poll-interval: 5s` (or higher, such as `30s`) as a fallback safety net.

### 2. Persistent database (PostgreSQL / MySQL)

Add `spring-boot-starter-jdbc` and your database driver (PostgreSQL or MySQL) so Spring Boot configures a `DataSource`. The starter automatically switches to `JdbcInvoiceRepository`, creates the `ton_invoice` table and its `order_id` index if missing, and scans `ton.startup-lookback` (24 hours by default) on startup to catch payments that arrived during downtime.

### 3. Multi-instance deployments

If you run several replicas of your application against a shared database:

- Keep `ton.listener-enabled: true` on a single worker instance (or handle idempotency across all instances in your `@EventListener`).
- Set `ton.listener-enabled: false` on web-only replicas that only create and query invoices. This avoids duplicate TonAPI polling from every pod.

### 4. REST endpoint example

Expose invoice creation and status lookup for your frontend, and map `TonPaymentException` to HTTP 409 when an order is already paid or has a conflicting open invoice:

```java
@RestController
@RequestMapping("/api/orders")
public class PaymentController {

    private final TonPaymentService payments;

    public PaymentController(TonPaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/{orderId}/invoice")
    public Invoice create(@PathVariable String orderId, @RequestParam BigDecimal amount, @RequestParam Currency currency) {
        return payments.createInvoice(amount, currency, orderId);
    }

    @GetMapping("/{orderId}/invoice")
    public ResponseEntity<Invoice> status(@PathVariable String orderId) {
        return ResponseEntity.of(payments.findByOrderId(orderId));
    }

    @ExceptionHandler(TonPaymentException.class)
    public ResponseEntity<Map<String, String>> conflict(TonPaymentException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }
}
```

## Testing on testnet

The starter includes a live integration test (`TonApiLiveTest`) that queries testnet TonAPI for the official testnet USDT master and `get_wallet_address`:

```bash
mvn test -Dton.live=true
```

To generate local JaCoCo coverage reports (uploaded to Codecov in CI):

```bash
mvn verify -Pcoverage
```

HTML reports are written to `ton-spring-boot-starter/target/site/jacoco/index.html` and `examples/demo/target/site/jacoco/index.html`.

To run a full end-to-end payment on testnet:

1. Switch Tonkeeper to Testnet and copy your wallet address into `TON_MERCHANT_WALLET`.
2. Create a testnet API key at [tonconsole.com](https://tonconsole.com) and set `TON_API_KEY` (required for `websocket` mode; for quick local checks without a key, pass `--ton.listener=poll`).
3. Get testnet TON from the current faucet listed on [ton.org](https://ton.org) (for example, `@testgiver_ton_bot` when active).
4. Start `examples/demo` as shown above and open http://localhost:8080. Create a TON invoice.
5. Open the Tonkeeper link on your testnet wallet and confirm the transfer without editing the amount or comment.
6. Within a few seconds the page status updates to `PAID` and the server logs `Order ... is paid`. Restart the demo app and query the same `orderId`: it stays `PAID` in H2.

## What this library does not do

`spring-ton` never asks for or stores a seed phrase and never sends outgoing transfers. It only watches incoming transactions on a wallet you control.

## Support

If this starter saves you time, you can support the project at [buymeacoffee.com/sparkyofficial](https://buymeacoffee.com/sparkyofficial).

## License

Apache License 2.0. See [LICENSE](LICENSE).
