# Contributing

Thank you for taking the time to contribute to spring-ton!

## Prerequisites

| Tool | Minimum version |
|------|----------------|
| JDK  | 17             |
| Maven | 3.9           |

## Building

```bash
mvn -B verify
```

This compiles the starter, runs all unit tests, and verifies the demo module.

## Running the demo locally

```bash
export TON_MERCHANT_WALLET=<your-testnet-wallet>
export TON_API_KEY=<your-tonconsole-key>
mvn -pl examples/demo spring-boot:run
```

Then open http://localhost:8080.

## Code style

- 4-space indentation for Java and XML, 2-space for YAML (see `.editorconfig`).
- Keep each change focused: one logical fix or feature per commit.
- Write or update tests for every behavioural change.

## Submitting changes

1. Fork the repository and create a branch off `main`.
2. Make your changes and ensure `mvn -B test` passes.
3. Open a pull request with a clear description of what changed and why.

## Reporting issues

Please use [GitHub Issues](https://github.com/SparkyOfficial-ops/spring-ton/issues) and include:
- Spring Boot version
- Java version
- Minimal reproduction steps or a failing test

## License

By contributing you agree that your work will be published under the
[Apache License 2.0](LICENSE).
