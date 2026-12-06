package com.queueflow.user;

import java.security.SecureRandom;

/** Senha temporária forte e exclusiva (20 caracteres, 4 classes, sem símbolos ambíguos). */
public final class TemporaryPassword {
    private static final String[] SETS = {
            "ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnpqrstuvwxyz", "23456789", "!@#$%*-_+="};
    private static final SecureRandom RNG = new SecureRandom();

    private TemporaryPassword() {}

    public static String generate() { return generate(20); }

    public static String generate(int length) {
        StringBuilder all = new StringBuilder();
        for (String s : SETS) all.append(s);
        char[] out = new char[length];
        for (int i = 0; i < SETS.length; i++) out[i] = SETS[i].charAt(RNG.nextInt(SETS[i].length()));
        for (int i = SETS.length; i < length; i++) out[i] = all.charAt(RNG.nextInt(all.length()));
        for (int i = length - 1; i > 0; i--) {
            int j = RNG.nextInt(i + 1);
            char t = out[i]; out[i] = out[j]; out[j] = t;
        }
        return new String(out);
    }
}
