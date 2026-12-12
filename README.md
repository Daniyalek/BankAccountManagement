# Bank Account Management

A Java console application for an Advanced Programming course. It simulates local bank accounts, transfers, mobile credit and installment loans using whole currency units.

[![CI](https://github.com/Daniyalek/BankAccountManagement/actions/workflows/ci.yml/badge.svg)](https://github.com/Daniyalek/BankAccountManagement/actions/workflows/ci.yml)

## Build and run

Install JDK 17 or newer and Maven 3.9 or newer. From the project root, run these commands on Windows, macOS or Linux.

```sh
mvn clean verify
java -jar target/bank-account-management.jar
```

Choose **Create Account** and save the four-digit account number shown by the app. A new account starts with a simulated balance of 10,000. Choose **Manage Account** to sign in with the account number and password. Passwords require at least eight characters with a Latin letter and a digit. The terminal hides password input when a Java console is available.

## Features

- Create an account, sign in, view the current balance and sign out.
- Add simulated funds and transfer money between different accounts. Transfers require the sender's password and record an entry for both accounts.
- Generate simulated mobile top-up codes for Hamrah Aval, Irancell and Rightel.
- Compare five installment loans, accept one active loan per account and pay it down. The app rounds total repayment to the nearest whole unit and accepts partial payments up to the outstanding amount.
- View account-specific transaction history. Accounts with an outstanding loan must pay it off before deletion.

## Local data

By default, the application writes to `data/accounts.json`. To select another data directory, pass it after the JAR name.

```sh
java -jar target/bank-account-management.jar ./my-bank-data
```

Account records, password hashes, loan balances and history are stored together. The app locks the data directory during each session and uses an atomic replacement when saving. Keep the directory on a filesystem that supports atomic replacement.

To migrate from the previous version, copy `UsersAccount.txt` and the optional `Transaction/` folder into a fresh data directory, then run the app with that directory. First launch imports the accounts and per-account histories into `accounts.json`. It re-hashes the legacy passwords. The original source files are retained and may contain cleartext passwords. Historical loan records did not include outstanding balances, so imported accounts start with no tracked loan balance.

This is an educational simulator. Use fictional names and passwords for demos. The app uses local file storage, and the credit codes are for demonstration.

## Tests

`mvn test` exercises the console flows and local storage using temporary directories and fictional accounts. The suite covers transfers, invalid input and navigation, purchases, loans, deletion, migration, data isolation and persistence. GitHub Actions builds and tests on Linux with Java 17 and Windows with Java 21.
