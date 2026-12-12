package io.github.daniyalek.bank;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class BankAccount {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int PASSWORD_ITERATIONS = 600_000;

    final String owner;
    final String number;
    private final String salt;
    private final String passwordHash;
    final List<String> history;
    long balance;
    long loanRemaining;

    BankAccount(String owner, String number, String password, long balance, List<String> history) {
        this.owner = owner;
        this.number = number;
        byte[] saltBytes = new byte[16];
        RANDOM.nextBytes(saltBytes);
        this.salt = Base64.getEncoder().encodeToString(saltBytes);
        this.passwordHash = Base64.getEncoder().encodeToString(hash(password, saltBytes));
        this.balance = balance;
        this.history = new ArrayList<>(history);
    }

    boolean matchesPassword(String password) {
        byte[] expected = Base64.getDecoder().decode(passwordHash);
        byte[] actual = hash(password, Base64.getDecoder().decode(salt));
        return MessageDigest.isEqual(expected, actual);
    }

    boolean isValid() {
        return owner != null && isAccountNumber(number) && salt != null && passwordHash != null
                && Base64.getDecoder().decode(salt).length == 16
                && Base64.getDecoder().decode(passwordHash).length == 32
                && loanRemaining >= 0 && history != null && !history.contains(null);
    }

    static boolean isAccountNumber(String number) {
        return number != null && number.matches("[0-9]{4}");
    }

    private static byte[] hash(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PASSWORD_ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Password hashing is unavailable", error);
        } finally {
            spec.clearPassword();
        }
    }
}
