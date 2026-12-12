package io.github.daniyalek.bank;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
    private static final String ALICE_PASSWORD = "FictionalAlice7";
    private static final String BOB_PASSWORD = "FictionalBob8";
    private static final Pattern ACCOUNT_NUMBER = Pattern.compile("Your Account Number: ([0-9]{4})");

    @TempDir
    Path data;

    @Test
    void createsDistinctAccountsAndPersistsDepositsAcrossSessions() throws IOException {
        String alice = create("Alice Example", ALICE_PASSWORD);
        String bob = create("Bob Example", BOB_PASSWORD);
        assertNotEquals(alice, bob);

        String output = session("2", alice, "wrong", ALICE_PASSWORD, "1",
                "zero", "0", "-5", "9223372036854775808", "500", "7", "3");
        assertTrue(output.contains("Wrong password."));
        assertTrue(output.contains("Enter a positive amount"));
        assertTrue(output.contains("Current balance: 10500"));

        String reopened = session("2", alice, ALICE_PASSWORD, "6", "7", "3");
        assertTrue(reopened.contains("Deposit: 500"));
        assertTrue(reopened.contains("LOGOUT"));
        assertEquals(10_500, stored(alice).balance);
        assertEquals(10_000, stored(bob).balance);

        String snapshot = Files.readString(data.resolve("accounts.json"));
        assertFalse(snapshot.contains(ALICE_PASSWORD));
        assertFalse(snapshot.contains(BOB_PASSWORD));
    }

    @Test
    void validatesTransferAndRecordsBothSides() throws IOException {
        String alice = create("Alice", ALICE_PASSWORD);
        String bob = create("Bob", BOB_PASSWORD);

        String output = session("2", alice, ALICE_PASSWORD, "2", "missing", alice, bob,
                "0", "-1", "10001", "oops", "250", "incorrect", ALICE_PASSWORD, "7", "3");
        assertTrue(output.contains("Choose another existing account."));
        assertTrue(output.contains("Transfer amount is invalid"));
        assertTrue(output.contains("Wrong password."));
        assertTrue(output.contains("Transfer successful."));
        assertEquals(9_750, stored(alice).balance);
        assertEquals(10_250, stored(bob).balance);
        assertTrue(session("2", alice, ALICE_PASSWORD, "6", "7", "3").contains("Transfer sent: 250 to " + bob));
        String recipientOutput = session("2", bob, BOB_PASSWORD, "6", "7", "3");
        assertTrue(recipientOutput.contains("Transfer received: 250 from " + alice));
        assertFalse(recipientOutput.contains("Transfer sent:"));
    }

    @Test
    void validatesMobileCreditAndKeepsHistoryAccountSpecific() throws IOException {
        String alice = create("Alice", ALICE_PASSWORD);
        String bob = create("Bob", BOB_PASSWORD);

        String output = session("2", alice, ALICE_PASSWORD, "4", "0", "2", "7", "5", "B", "3",
                "1", "6", "7", "2", bob, BOB_PASSWORD, "6", "7", "3");
        assertTrue(output.contains("Invalid entry"));
        assertTrue(output.contains("Insufficient balance to buy credit"));
        assertTrue(Pattern.compile("Your simulated credit code: [0-9]{20}\\R").matcher(output).find());
        assertEquals(9_000, stored(alice).balance);
        assertEquals(10_000, stored(bob).balance);
        assertTrue(stored(alice).history.stream().anyMatch(event -> event.startsWith("Buy credit: 1000 (Rightel)")));
        assertFalse(stored(bob).history.stream().anyMatch(event -> event.contains("Buy credit")));
    }

    @Test
    void requiresLoanConfirmationAndTracksRepayment() throws IOException {
        String account = create("Alice", ALICE_PASSWORD);
        String output = session("2", account, ALICE_PASSWORD, "5", "2", "1",
                "8", "5", "maybe", "N", "1", "Y", "7", "3");
        assertTrue(output.contains("There is no active loan."));
        assertTrue(output.contains("50,000,000 at 15% for 10 months"));
        assertTrue(output.contains("Invalid entry"));
        assertEquals(10_010_000, stored(account).balance);
        long total = stored(account).loanRemaining;
        assertTrue(total > 10_000_000);

        output = session("2", account, ALICE_PASSWORD, "3", "5", "1", "2",
                "-10", "0", Long.toString(total + 1), "1000", "7", "3");
        assertTrue(output.contains("Pay off the active loan before deleting"));
        assertTrue(output.contains("An active loan already exists"));
        assertTrue(output.contains("Payment must be positive"));
        assertEquals(total - 1_000, stored(account).loanRemaining);
        assertEquals(10_009_000, stored(account).balance);

        session("2", account, ALICE_PASSWORD, "1", "1000000", "5", "2", Long.toString(total - 1_000),
                "7", "3");
        assertEquals(0, stored(account).loanRemaining);
        assertEquals(11_010_000 - total, stored(account).balance);
    }

    @Test
    void rejectsBalanceOverflow() throws IOException {
        String account = create("Alice", ALICE_PASSWORD);
        String output = session("2", account, ALICE_PASSWORD, "1", Long.toString(Long.MAX_VALUE),
                Long.toString(Long.MAX_VALUE - 10_000), "1", "1", "B", "5", "1", "1", "F", "3");
        assertTrue(output.contains("Enter a positive amount within the balance limit."));
        assertTrue(output.contains("The loan would exceed the balance limit."));
        assertEquals(Long.MAX_VALUE, stored(account).balance);
        assertEquals(0, stored(account).loanRemaining);
    }

    @Test
    void deletesOnlyAfterAuthenticationAndReturnsToHome() throws IOException {
        String account = create("Alice", ALICE_PASSWORD);
        String output = session("2", account, ALICE_PASSWORD, "3", "wrong", "B", "3",
                ALICE_PASSWORD, "2", account, "B", "3");
        assertTrue(output.contains("Wrong password."));
        assertTrue(output.contains("Your account has been deleted."));
        assertTrue(output.contains("Account number not found."));
        assertNull(stored(account));
    }

    @Test
    void handlesNavigationAndEndOfInputWithoutWritingAnUnfinishedOperation() throws IOException {
        String account = create("Alice", ALICE_PASSWORD);
        String output = session("not-a-menu", "2", account, ALICE_PASSWORD, "5", "1", "1", "F",
                "2", account, ALICE_PASSWORD, "4", "1", "F", "2", account, ALICE_PASSWORD, "1");
        assertTrue(output.contains("Invalid entry"));
        assertEquals(10_000, stored(account).balance);
        assertEquals(0, stored(account).loanRemaining);
        try (var files = Files.list(data)) {
            assertFalse(files.anyMatch(file -> file.toString().endsWith(".tmp")));
        }
    }

    @Test
    void importsLegacyAccountsAndHistoryOnce() throws IOException {
        Path legacy = data.resolve("UsersAccount.txt");
        Files.writeString(legacy, """
                {"Owner":"Legacy Example","Password":"FakeLegacy3","accountNumber":"0027","inventoryList":[{"Balance":23000}]}
                """);
        Files.createDirectory(data.resolve("Transaction"));
        Files.writeString(data.resolve("Transaction/0027.txt"), "\"Legacy deposit\"\n");

        String output = session("2", "0027", "FakeLegacy3", "6", "7", "3");
        assertTrue(output.contains("Current balance: 23000"));
        assertTrue(output.contains("Legacy deposit"));
        assertFalse(Files.readString(data.resolve("accounts.json")).contains("FakeLegacy3"));

        Files.writeString(legacy, "ignored after migration");
        assertTrue(session("2", "0027", "FakeLegacy3", "6", "7", "3").contains("Legacy deposit"));
        assertEquals(0, stored("0027").loanRemaining);
    }

    @Test
    void reportsCorruptDataWithoutOverwritingIt() throws IOException {
        Path file = data.resolve("accounts.json");
        Files.writeString(file, "{broken");
        Result result = run("1", "Alice", ALICE_PASSWORD, "3");
        assertEquals(1, result.status());
        assertTrue(result.errors().contains("Unable to use bank data"));
        assertEquals("{broken", Files.readString(file));
    }

    @Test
    void refusesToOpenAnInUseDataDirectory() throws IOException {
        try (FileChannel channel = FileChannel.open(data.resolve(".bank.lock"), CREATE, WRITE);
             FileLock lock = channel.lock()) {
            assertTrue(lock.isValid());
            Result result = run("3");
            assertEquals(1, result.status());
            assertTrue(result.errors().contains("already in use"));
        }
        assertFalse(Files.exists(data.resolve("accounts.json")));
    }

    @Test
    void calculatesZeroInterestAndInterestBearingPayment() {
        assertEquals(100.0, new Loan(1_200, 12, 0).monthlyPayment(), 0.00001);
        assertEquals(1_200, new Loan(1_200, 12, 0).totalPayment());
        assertEquals(88.8487887, new Loan(1_000, 12, 12).monthlyPayment(), 0.00001);
        assertEquals(1_066, new Loan(1_000, 12, 12).totalPayment());
    }

    private String create(String name, String password) {
        String output = session("1", name, "short", password, "3");
        assertTrue(output.contains("Use at least eight characters"));
        var match = ACCOUNT_NUMBER.matcher(output);
        assertTrue(match.find());
        return match.group(1);
    }

    private BankAccount stored(String number) throws IOException {
        return new BankStore(data).accounts.get(number);
    }

    private String session(String... commands) {
        Result result = run(commands);
        assertEquals(0, result.status(), result.errors());
        assertTrue(result.errors().isEmpty(), result.errors());
        return result.output();
    }

    private Result run(String... commands) {
        var stdout = new ByteArrayOutputStream();
        var stderr = new ByteArrayOutputStream();
        try (var input = new Scanner(String.join("\n", commands));
             var out = new PrintStream(stdout, true, UTF_8);
             var err = new PrintStream(stderr, true, UTF_8)) {
            int status = Main.run(new String[]{data.toString()}, input, null, out, err);
            return new Result(status, stdout.toString(UTF_8), stderr.toString(UTF_8));
        }
    }

    private record Result(int status, String output, String errors) { }
}
