package io.github.daniyalek.bank;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

final class BankStore {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type ACCOUNT_LIST = new TypeToken<List<BankAccount>>() { }.getType();

    private final Path directory;
    private final Path snapshot;
    final Map<String, BankAccount> accounts = new LinkedHashMap<>();

    BankStore(Path directory) throws IOException {
        this.directory = directory;
        snapshot = directory.resolve("accounts.json");
        try {
            load();
        } catch (JsonParseException | IllegalArgumentException error) {
            throw new IOException("Account data is invalid in " + directory, error);
        }
    }

    void save() throws IOException {
        Path temporary = Files.createTempFile(directory, "accounts-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary)) {
                JSON.toJson(List.copyOf(accounts.values()), ACCOUNT_LIST, writer);
            }
            try (FileChannel file = FileChannel.open(temporary, WRITE)) {
                file.force(true);
            }
            Files.move(temporary, snapshot, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void load() throws IOException {
        try (Reader reader = Files.newBufferedReader(snapshot)) {
            List<BankAccount> loaded = JSON.fromJson(reader, ACCOUNT_LIST);
            if (loaded == null) {
                throw new IOException("Expected an account list in " + snapshot);
            }
            for (BankAccount account : loaded) {
                add(account);
            }
        } catch (NoSuchFileException missingSnapshot) {
            importLegacy();
        }
    }

    private void importLegacy() throws IOException {
        Path legacy = directory.resolve("UsersAccount.txt");
        List<String> lines;
        try {
            lines = Files.readAllLines(legacy);
        } catch (NoSuchFileException missingLegacy) {
            return;
        }
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            LegacyAccount old = JSON.fromJson(line, LegacyAccount.class);
            if (old == null || old.Owner == null || old.Password == null
                    || !BankAccount.isAccountNumber(old.accountNumber) || old.inventoryList == null
                    || old.inventoryList.size() != 1 || old.inventoryList.get(0) == null) {
                throw new IOException("Invalid legacy account in " + legacy);
            }
            List<String> history = readLegacyHistory(old.accountNumber);
            add(new BankAccount(old.Owner, old.accountNumber, old.Password,
                    old.inventoryList.get(0).Balance, history));
        }
        save();
    }

    private List<String> readLegacyHistory(String number) throws IOException {
        Path file = directory.resolve("Transaction").resolve(number + ".txt");
        try {
            return Files.readAllLines(file).stream()
                    .filter(line -> !line.isBlank())
                    .map(line -> JSON.fromJson(line, String.class))
                    .filter(Objects::nonNull)
                    .toList();
        } catch (NoSuchFileException missingHistory) {
            return List.of();
        }
    }

    private void add(BankAccount account) throws IOException {
        if (account == null || !account.isValid()
                || accounts.putIfAbsent(account.number, account) != null) {
            throw new IOException("Invalid or duplicate account in " + directory);
        }
    }

    private static final class LegacyAccount {
        String Owner;
        String Password;
        String accountNumber;
        List<LegacyInventory> inventoryList;
    }

    private static final class LegacyInventory {
        int Balance;
    }
}
