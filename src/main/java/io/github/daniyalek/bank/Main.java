package io.github.daniyalek.bank;

import java.io.Console;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

public final class Main {
    private static final long OPENING_BALANCE = 10_000;
    private static final int ACCOUNT_LIMIT = 10_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<String> OPERATORS = List.of("Hamrah Aval", "Irancell", "Rightel");
    private static final List<Integer> CREDIT_AMOUNTS = List.of(1_000, 2_000, 5_000, 10_000, 20_000, 50_000);
    private static final List<Loan> LOANS = List.of(
            new Loan(10_000_000, 10, 3), new Loan(20_000_000, 10, 4),
            new Loan(30_000_000, 12, 7), new Loan(40_000_000, 12, 10),
            new Loan(50_000_000, 10, 15));
    private static final String BACK = " (B for back / F for first page)";
    private static final String INVALID = "Invalid entry, try again.";

    private final Scanner input;
    private final Console console;
    private final PrintStream out;
    private final BankStore store;

    private Main(Scanner input, Console console, PrintStream out, BankStore store) {
        this.input = input;
        this.console = console;
        this.out = out;
        this.store = store;
    }

    public static void main(String[] args) {
        int status = run(args, new Scanner(System.in), System.console(), System.out, System.err);
        if (status != 0) {
            System.exit(status);
        }
    }

    static int run(String[] args, Scanner input, Console console, PrintStream out, PrintStream err) {
        if (args.length > 1 || (args.length == 1 && args[0].equals("--help"))) {
            out.println("Usage: java -jar bank-account-management.jar [data-directory]");
            return args.length > 1 ? 2 : 0;
        }
        try {
            Path directory = Path.of(args.length == 0 ? "data" : args[0]).toAbsolutePath().normalize();
            Files.createDirectories(directory);
            try (FileChannel channel = FileChannel.open(directory.resolve(".bank.lock"), CREATE, WRITE);
                 FileLock lock = channel.tryLock()) {
                if (lock == null) {
                    throw new IOException("Data directory is already in use: " + directory);
                }
                new Main(input, console, out, new BankStore(directory)).home();
            }
            return 0;
        } catch (EndOfInput end) {
            return 0;
        } catch (OverlappingFileLockException error) {
            err.println("Data directory is already in use.");
            return 1;
        } catch (IOException | InvalidPathException error) {
            err.println("Unable to use bank data: " + error.getMessage());
            return 1;
        }
    }

    private void home() throws IOException {
        while (true) {
            switch (read("Welcome\n1-Create Account\n2-Manage Account\n3-Exit\nChoose with number:")) {
                case "1" -> createAccount();
                case "2" -> login();
                case "3" -> { return; }
                default -> out.println(INVALID);
            }
        }
    }

    private void createAccount() throws IOException {
        if (store.accounts.size() >= ACCOUNT_LIMIT) {
            out.println("All account numbers are in use.");
            return;
        }
        while (true) {
            String owner = read("Username: (B for back)");
            if (isBack(owner)) {
                return;
            }
            if (owner.isBlank()) {
                out.println(INVALID);
                continue;
            }
            while (true) {
                String password = readPassword("Password:" + BACK);
                if (isHome(password)) {
                    return;
                }
                if (isBack(password)) {
                    break;
                }
                if (password.length() < 8 || !password.matches(".*[A-Za-z].*")
                        || !password.matches(".*[0-9].*")) {
                    out.println("Use at least eight characters with a letter and a digit.");
                    continue;
                }
                String number = nextAccountNumber();
                store.accounts.put(number, new BankAccount(owner, number, password, OPENING_BALANCE, List.of()));
                store.save();
                out.println("Your Account Number: " + number);
                return;
            }
        }
    }

    private String nextAccountNumber() {
        int start = RANDOM.nextInt(ACCOUNT_LIMIT);
        for (int offset = 0; offset < ACCOUNT_LIMIT; offset++) {
            String number = String.format(Locale.ROOT, "%04d", (start + offset) % ACCOUNT_LIMIT);
            if (!store.accounts.containsKey(number)) {
                return number;
            }
        }
        throw new IllegalStateException("No account number is available");
    }

    private void login() throws IOException {
        while (true) {
            String number = read("Account Number: (B for back)");
            if (isBack(number)) {
                return;
            }
            BankAccount account = store.accounts.get(number);
            if (account == null) {
                out.println("Account number not found.");
                continue;
            }
            while (true) {
                String password = readPassword("Password:" + BACK);
                if (isHome(password)) {
                    return;
                }
                if (isBack(password)) {
                    break;
                }
                if (!account.matchesPassword(password)) {
                    out.println("Wrong password.");
                    continue;
                }
                record(account, "LOGIN");
                manage(account);
                return;
            }
        }
    }

    private void manage(BankAccount account) throws IOException {
        while (true) {
            out.println("Current balance: " + account.balance);
            Screen next = switch (read("""
                    1-Increase Balance
                    2-Transfer Money
                    3-Delete Account
                    4-Buy Credit
                    5-Loans
                    6-Transaction History
                    7-Log Out
                    Choose with number:""")) {
                case "1" -> deposit(account);
                case "2" -> transfer(account);
                case "3" -> delete(account);
                case "4" -> buyCredit(account);
                case "5" -> loans(account);
                case "6" -> {
                    account.history.forEach(out::println);
                    yield Screen.ACCOUNT;
                }
                case "7" -> Screen.HOME;
                default -> {
                    out.println(INVALID);
                    yield Screen.ACCOUNT;
                }
            };
            if (next == Screen.HOME) {
                record(account, "LOGOUT");
                return;
            }
            if (next == Screen.DELETED) {
                return;
            }
        }
    }

    private Screen deposit(BankAccount account) throws IOException {
        while (true) {
            String value = read("Enter your amount:" + BACK);
            if (isNavigation(value)) {
                return navigation(value);
            }
            long amount = positiveAmount(value);
            if (amount == 0 || !canAdd(account.balance, amount)) {
                out.println("Enter a positive amount within the balance limit.");
                continue;
            }
            account.balance += amount;
            record(account, "Deposit: " + amount);
            out.println("Deposit successful.");
            return Screen.ACCOUNT;
        }
    }

    private Screen transfer(BankAccount sender) throws IOException {
        while (true) {
            String number = read("Enter the destination account number:" + BACK);
            if (isNavigation(number)) {
                return navigation(number);
            }
            BankAccount receiver = store.accounts.get(number);
            if (receiver == null || receiver == sender) {
                out.println("Choose another existing account.");
                continue;
            }
            out.println("Recipient: " + receiver.owner);
            while (true) {
                String value = read("Enter transfer amount:" + BACK);
                if (isHome(value)) {
                    return Screen.HOME;
                }
                if (isBack(value)) {
                    break;
                }
                long amount = positiveAmount(value);
                if (amount == 0 || amount > sender.balance || !canAdd(receiver.balance, amount)) {
                    out.println("Transfer amount is invalid or exceeds the available balance or limit.");
                    continue;
                }
                Screen next = confirmTransfer(sender, receiver, amount);
                if (next != Screen.BACK) {
                    return next;
                }
            }
        }
    }

    private Screen confirmTransfer(BankAccount sender, BankAccount receiver, long amount) throws IOException {
        while (true) {
            String password = readPassword("Confirm with your password:" + BACK);
            if (isHome(password)) {
                return Screen.HOME;
            }
            if (isBack(password)) {
                return Screen.BACK;
            }
            if (!sender.matchesPassword(password)) {
                out.println("Wrong password.");
                continue;
            }
            sender.balance -= amount;
            receiver.balance += amount;
            addHistory(sender, "Transfer sent: " + amount + " to " + receiver.number);
            record(receiver, "Transfer received: " + amount + " from " + sender.number);
            out.println("Transfer successful.");
            return Screen.ACCOUNT;
        }
    }

    private Screen delete(BankAccount account) throws IOException {
        if (account.loanRemaining > 0) {
            out.println("Pay off the active loan before deleting this account.");
            return Screen.ACCOUNT;
        }
        while (true) {
            String password = readPassword("Confirm account deletion with your password:" + BACK);
            if (isNavigation(password)) {
                return navigation(password);
            }
            if (!account.matchesPassword(password)) {
                out.println("Wrong password.");
                continue;
            }
            store.accounts.remove(account.number);
            store.save();
            out.println("Your account has been deleted.");
            return Screen.DELETED;
        }
    }

    private Screen buyCredit(BankAccount account) throws IOException {
        while (true) {
            String operatorChoice = read("1-Hamrah Aval\n2-Irancell\n3-Rightel" + BACK);
            if (isNavigation(operatorChoice)) {
                return navigation(operatorChoice);
            }
            int operatorIndex = menuIndex(operatorChoice, OPERATORS.size());
            if (operatorIndex < 0) {
                out.println(INVALID);
                continue;
            }
            while (true) {
                String value = read("1-1000\n2-2000\n3-5000\n4-10000\n5-20000\n6-50000" + BACK);
                if (isHome(value)) {
                    return Screen.HOME;
                }
                if (isBack(value)) {
                    break;
                }
                int amountIndex = menuIndex(value, CREDIT_AMOUNTS.size());
                if (amountIndex < 0) {
                    out.println(INVALID);
                    continue;
                }
                int amount = CREDIT_AMOUNTS.get(amountIndex);
                if (amount > account.balance) {
                    out.println("Insufficient balance to buy credit.");
                    continue;
                }
                account.balance -= amount;
                record(account, "Buy credit: " + amount + " (" + OPERATORS.get(operatorIndex) + ")");
                StringBuilder code = new StringBuilder(20);
                for (int digit = 0; digit < 20; digit++) {
                    code.append(RANDOM.nextInt(10));
                }
                out.println("Your simulated credit code: " + code);
                return Screen.ACCOUNT;
            }
        }
    }

    private Screen loans(BankAccount account) throws IOException {
        while (true) {
            out.println("Outstanding loan: " + account.loanRemaining);
            String choice = read("1-Get Loan\n2-Make Loan Payment" + BACK);
            if (isNavigation(choice)) {
                return navigation(choice);
            }
            Screen next = switch (choice) {
                case "1" -> takeLoan(account);
                case "2" -> payLoan(account);
                default -> {
                    out.println(INVALID);
                    yield Screen.BACK;
                }
            };
            if (next != Screen.BACK) {
                return next;
            }
        }
    }

    private Screen takeLoan(BankAccount account) throws IOException {
        if (account.loanRemaining > 0) {
            out.println("An active loan already exists.");
            return Screen.BACK;
        }
        while (true) {
            for (int i = 0; i < LOANS.size(); i++) {
                Loan loan = LOANS.get(i);
                out.printf(Locale.ROOT, "%d - %,d at %d%% for %d months%n",
                        i + 1, loan.principal(), loan.annualRate(), loan.months());
            }
            String choice = read("Choose a loan plan:" + BACK);
            if (isHome(choice)) {
                return Screen.HOME;
            }
            if (isBack(choice)) {
                return Screen.BACK;
            }
            int index = menuIndex(choice, LOANS.size());
            if (index < 0) {
                out.println(INVALID);
                continue;
            }
            Loan loan = LOANS.get(index);
            if (!canAdd(account.balance, loan.principal())) {
                out.println("The loan would exceed the balance limit.");
                return Screen.BACK;
            }
            out.printf(Locale.ROOT, "Estimated monthly payment: %,.2f%nTotal repayment: %,d%n",
                    loan.monthlyPayment(), loan.totalPayment());
            while (true) {
                String confirm = read("Confirm loan? (Y/N, B for back / F for first page)");
                if (isHome(confirm)) {
                    return Screen.HOME;
                }
                if (isBack(confirm) || confirm.equalsIgnoreCase("N")) {
                    break;
                }
                if (confirm.equalsIgnoreCase("Y")) {
                    account.balance += loan.principal();
                    account.loanRemaining = loan.totalPayment();
                    record(account, "Loan issued: " + loan.principal() + ", total due: " + account.loanRemaining);
                    out.println("Loan issued.");
                    return Screen.ACCOUNT;
                }
                out.println(INVALID);
            }
        }
    }

    private Screen payLoan(BankAccount account) throws IOException {
        if (account.loanRemaining == 0) {
            out.println("There is no active loan.");
            return Screen.BACK;
        }
        while (true) {
            String value = read("Enter payment amount:" + BACK);
            if (isHome(value)) {
                return Screen.HOME;
            }
            if (isBack(value)) {
                return Screen.BACK;
            }
            long amount = positiveAmount(value);
            if (amount == 0 || amount > account.loanRemaining || amount > account.balance) {
                out.println("Payment must be positive and within the balance and outstanding loan.");
                continue;
            }
            account.balance -= amount;
            account.loanRemaining -= amount;
            record(account, "Loan payment: " + amount + ", remaining: " + account.loanRemaining);
            out.println("Loan payment successful.");
            return Screen.ACCOUNT;
        }
    }

    private void record(BankAccount account, String event) throws IOException {
        addHistory(account, event);
        store.save();
    }

    private void addHistory(BankAccount account, String event) {
        account.history.add(event + " | " + LocalDateTime.now().format(TIMESTAMP));
    }

    private String read(String prompt) {
        return readLine(prompt, false).strip();
    }

    private String readPassword(String prompt) {
        return readLine(prompt, true);
    }

    private String readLine(String prompt, boolean password) {
        out.println(prompt);
        if (console == null) {
            if (input.hasNextLine()) {
                return input.nextLine();
            }
        } else if (password) {
            char[] chars = console.readPassword();
            if (chars != null) {
                try {
                    return new String(chars);
                } finally {
                    Arrays.fill(chars, '\0');
                }
            }
        } else {
            String line = console.readLine();
            if (line != null) {
                return line;
            }
        }
        throw new EndOfInput();
    }

    private static long positiveAmount(String value) {
        try {
            long amount = Long.parseLong(value);
            return Math.max(0, amount);
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static boolean canAdd(long balance, long amount) {
        return balance <= Long.MAX_VALUE - amount;
    }

    private static int menuIndex(String value, int size) {
        long option = positiveAmount(value);
        return option > 0 && option <= size ? (int) option - 1 : -1;
    }

    private static boolean isNavigation(String value) {
        return isBack(value) || isHome(value);
    }

    private static boolean isBack(String value) {
        return value.equalsIgnoreCase("B");
    }

    private static boolean isHome(String value) {
        return value.equalsIgnoreCase("F");
    }

    private static Screen navigation(String value) {
        return isHome(value) ? Screen.HOME : Screen.ACCOUNT;
    }

    private enum Screen { ACCOUNT, HOME, BACK, DELETED }

    private static final class EndOfInput extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
