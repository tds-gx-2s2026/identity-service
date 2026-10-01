package com.udesax.identity_service.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Contraseñas temporales para el alta de administradores (#50). El SuperAdmin
 * las dicta o copia, así que se evitan los caracteres que se confunden (0/O,
 * 1/l/I). Siempre cumplen {@link PasswordPolicy}: al menos una mayúscula y un
 * número garantizados, el resto al azar.
 */
@Component
public class TemporaryPasswordGenerator {

    private static final int LENGTH = 16;
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
    private static final String DIGITS = "23456789";
    private static final String ALL = UPPER + LOWER + DIGITS;

    private final SecureRandom random = new SecureRandom();

    public String generate() {
        List<Character> characters = new ArrayList<>(LENGTH);
        characters.add(pick(UPPER));
        characters.add(pick(DIGITS));
        while (characters.size() < LENGTH) {
            characters.add(pick(ALL));
        }
        Collections.shuffle(characters, random);
        StringBuilder password = new StringBuilder(LENGTH);
        characters.forEach(password::append);
        return password.toString();
    }

    private char pick(String alphabet) {
        return alphabet.charAt(random.nextInt(alphabet.length()));
    }
}
