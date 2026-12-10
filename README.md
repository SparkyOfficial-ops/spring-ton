# ton-spring-boot-starter

**[📖 Документация и примеры → sparkyofficial-ops.github.io/spring-ton](https://sparkyofficial-ops.github.io/spring-ton)**

Java-бэкенд на Spring Boot принимает TON и USDT на свой кошелёк без Stripe и без криптопроцессинга.

Разработчик добавляет зависимость, пишет три поля в `application.yml` и слушает обычное Spring-событие. Стартер сам выдаёт комментарий к платежу, ссылку, QR и в фоне сверяет входящие переводы.

## Подключение

### JitPack

Добавьте репозиторий:

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>
```

Maven:

```xml
<dependency>
    <groupId>com.github.SparkyOfficial-ops</groupId>
    <artifactId>ton-spring-boot-starter</artifactId>
    <version>v1.0.0</version>
</dependency>
```

Gradle:

```gradle
implementation "com.github.SparkyOfficial-ops:ton-spring-boot-starter:v1.0.0"
```

### Локальная сборка

Собрать и поставить стартер в локальный Maven:

```bash
mvn -pl ton-spring-boot-starter -am install
```

Нужны Java 17 и Spring Boot 3.2 или новее.

## Конфигурация

```yaml
ton:
  merchant-wallet: "UQ..."   # кошелёк, куда приходят деньги
  api-key: "your-tonapi-token"
  accepted-assets: [ TON, USDT ]
```

`api-key` берётся в [Tonconsole](https://tonconsole.com). Пустое значение тоже работает, но TonAPI быстро упирается в лимит.

Ключ и адрес можно не класть в git:

```yaml
ton:
  merchant-wallet: ${TON_MERCHANT_WALLET}
  api-key: ${TON_API_KEY}
  accepted-assets: [ TON, USDT ]
```

Остальное уже заполнено. Имеет смысл менять, если поднимаете тестовую сеть или хотите дольше держать счёт открытым:

```yaml
ton:
  network: mainnet          # mainnet | testnet
  listener: poll            # poll | websocket
  poll-interval: 5s
  invoice-ttl: 30m
  accept-overpayment: false # true — засчитает перевод больше суммы счёта
  listener-enabled: true
```

`websocket` сразу будит проверку, когда TonAPI видит транзакцию на кошельке. Опрос по расписанию при этом остаётся: если сокет отвалился, оплата всё равно найдётся.

На testnet официальный USDT — жетон `kQD0GKBM8ZbryVk2aESmzfU6b9b_8era_IkvBSELujFZPsyy`. Свой мастер задаётся через `ton.usdt-master`.

## Счёт

```java
import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.TonPaymentService;

Invoice invoice = tonPaymentService.createInvoice(
        BigDecimal.valueOf(15.0), Currency.USDT, "order_777");

String memo = invoice.getMemo();             // pay-a1b2c3d4e5
String link = invoice.getPaymentLink();      // ton://transfer/...
String tonkeeper = invoice.getTonkeeperLink();
byte[] qr = invoice.getQrPng();
```

Покупатель отправляет ровно эту сумму на ваш кошелёк и вставляет `memo` в комментарий. Для USDT ссылка уже содержит официальный мастер жетона, сумму в минимальных единицах (6 знаков) и текст комментария. Для TON сумма в наноTON (9 знаков).

Повторный вызов с тем же `orderId`, пока счёт ещё можно оплатить, вернёт тот же счёт. После оплаты повторный вызов бросит `TonPaymentException`.

`getStatus()` переходит в `EXPIRED` сразу после `invoice-ttl`. Ещё `expiry-grace` (по умолчанию 3 минуты) `createInvoice` для того же `orderId` возвращает этот счёт, чтобы принять перевод, который уже ушёл из кошелька. В интерфейсе при `EXPIRED` ссылку на оплату скрывают: игроку не предлагают платить по просроченному счёту, а перевод из окна ожидания по-прежнему закрывает заказ.

## Оплата

```java
import dev.springton.TonPaymentSuccessEvent;
import org.springframework.context.event.EventListener;

@EventListener
public void onPaymentSuccess(TonPaymentSuccessEvent event) {
    String orderId = event.getOrderId(); // "order_777"
    // Отгружаем товар. Повторно этот счёт не придёт.
}
```

В событии есть сумма, валюта, хэш транзакции, адрес отправителя и сам счёт. `event.isLate()` означает, что перевод попал в индекс уже после `invoice-ttl`, но внутри короткого окна ожидания (по умолчанию 3 минуты).

Слушатель лучше делать идемпотентным по `orderId`: обработчик, который бросил исключение, второй раз не вызывается, деньги при этом уже зачислены на кошелёк.

## Что стартер проверяет

Символ «USDT» на TON ничего не значит: такой жетон может выпустить кто угодно. Перед событием стартер требует одновременно:

- комментарий совпал с memo открытого счёта;
- получатель — это `merchant-wallet`;
- сумма совпала с суммой счёта (или больше, если включён `accept-overpayment`);
- для USDT мастер жетона — официальный контракт Tether `EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs`;
- кошелёк жетона получателя совпал с адресом, который официальный мастер вернул из `get_wallet_address` для вашего кошелька;
- у жетона 6 десятичных знаков;
- перевод завершён (`in_progress = false`), статус `ok`, и TonAPI не пометил событие как scam;
- этот счёт ещё не оплачен, а время перевода попадает в срок жизни счёта.

Недоплата, чужой жетон, чужой кошелёк жетона и перевод TON по счёту в USDT счёт не закрывают. Пока TonAPI не вернул кошелёк жетона, USDT-перевод не засчитывается и не пропускается: следующая проверка увидит его снова.

Свой `InvoiceRepository` вызывается из фонового потока и из потока, который создаёт счёт. Реализация должна быть потокобезопасной.

## Где лежат счета

Если у приложения есть `DataSource`, счета пишутся в таблицу `ton_invoice`. После рестарта слушатель читает их снова и догоняет оплату за `startup-lookback` (сутки). Без базы стартер держит счета в памяти: они пропадают вместе с процессом.

Режим задаётся явно:

```yaml
ton:
  repository: auto    # auto | memory | jdbc
```

`jdbc` без `DataSource` не даёт приложению подняться. Свой бин `InvoiceRepository` по-прежнему заменяет оба встроенных хранилища. Его вызывают и HTTP-поток, и фоновый слушатель.

## Пример

Каталог `examples/demo` — страница, которая выписывает счёт, показывает QR и опрашивает статус. Счета лежат в файле H2 `examples/demo/data/invoices`.

```powershell
$env:TON_MERCHANT_WALLET = "UQ..."
$env:TON_API_KEY = "..."
mvn -pl ton-spring-boot-starter -am install -DskipTests
mvn -pl examples/demo spring-boot:run
```

Адрес и ключ читаются из окружения: `TON_MERCHANT_WALLET` и `TON_API_KEY`. Страница открывается на http://localhost:8080.

## Платёж в testnet

Стартер умеет прочитать testnet TonAPI: официальный тестовый USDT и `get_wallet_address` проверяются тестом `TonApiLiveTest` (`mvn test -Dton.live=true`). Саму монету отправить может только кошелёк, чья сид-фраза есть у вас. Библиотека её не хранит и не просит.

1. В Tonkeeper включите Testnet и скопируйте адрес кошелька. Это значение `TON_MERCHANT_WALLET`.
2. Ключ возьмите на https://tonconsole.com для testnet и положите в `TON_API_KEY`.
3. Получите тестовые TON. Актуальный кран публикует https://ton.org в разделе testnet; долго работал бот `@testgiver_ton_bot`. Если бот молчит, кран сменился — ищите текущий на ton.org, а не старую ссылку.
4. Запустите пример из раздела выше и откройте http://localhost:8080. Создайте счёт в TON: тестовый USDT в кошельке бывает не у всех, а TON с крана есть.
5. На телефоне с включённым testnet откройте ссылку Tonkeeper со страницы и подтвердите перевод. Комментарий уже подставлен, сумму не меняйте.
6. В течение нескольких секунд статус на странице станет `PAID`, а в логе появится `Order ... is paid`. Остановите процесс и запустите снова: тот же `orderId` на странице по-прежнему `PAID`, потому что строка лежит в H2.

## Публикация в Maven Central

Выкладку делает владелец namespace. У `dev.springton` его нет, пока вы не подтвердите домен `springton.dev` или не смените `groupId` на тот, который Central вам уже проверил, обычно `io.github.<пользователь>`.

1. Аккаунт и токен: https://central.sonatype.com. Токен — это пара username и password.
2. В `~/.m2/settings.xml` сервер с id `central` и этой парой.
3. В `ton-spring-boot-starter/pom.xml` поправьте `groupId`, `url` и `scm` на свой репозиторий. Central сверяет namespace с `groupId`.
4. Нужны GPG-ключ (`gpg --full-generate-key`) и экспорт публичной части в https://keys.openpgp.org.
5. Из корня репозитория:

```bash
mvn -pl ton-spring-boot-starter -am deploy -Prelease
```

Профиль `release` прикладывает sources и javadoc, подписывает артефакты и отправляет их через `central-publishing-maven-plugin`. Без токена и ключа команда остановится на подписи или на отказе портала. Это ожидаемо: секрет в репозиторий класть не нужно.

## Чего библиотека не делает

Она не хранит сид-фразу и не отправляет исходящие переводы. Это только приём оплаты на кошелёк, который контролируете вы.
