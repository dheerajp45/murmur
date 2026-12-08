package com.dheeraj.murmur;

import java.util.HashMap;
import java.util.Map;

/**
 * Converts Devanagari/Telugu script into Latin (Hinglish/Tenglish style),
 * e.g. "నమస్కారం" -> "namaskaaram", "कमल" -> "kamal".
 * Text that is already Latin is left untouched.
 */
public final class Romanizer {

    private static final Map<Character, String> CONSONANTS = new HashMap<>();
    private static final Map<Character, String> VOWELS = new HashMap<>();
    private static final Map<Character, String> MATRAS = new HashMap<>();
    private static final Map<Character, String> SIGNS = new HashMap<>();
    private static final Map<Character, Character> DIGITS = new HashMap<>();

    static {
        // Devanagari consonants (base without inherent 'a')
        putAll(CONSONANTS,
                "क", "k", "ख", "kh", "ग", "g", "घ", "gh", "ङ", "ng",
                "च", "ch", "छ", "chh", "ज", "j", "झ", "jh", "ञ", "ny",
                "ट", "t", "ठ", "th", "ड", "d", "ढ", "dh", "ण", "n",
                "त", "t", "थ", "th", "द", "d", "ध", "dh", "न", "n",
                "प", "p", "फ", "ph", "ब", "b", "भ", "bh", "म", "m",
                "य", "y", "र", "r", "ल", "l", "ळ", "l", "व", "v",
                "श", "sh", "ष", "sh", "स", "s", "ह", "h",
                "क़", "q", "ख़", "kh", "ग़", "gh", "ज़", "z", "ड़", "r",
                "ढ़", "rh", "फ़", "f", "य़", "y");

        // Devanagari independent vowels
        putAll(VOWELS,
                "अ", "a", "आ", "aa", "इ", "i", "ई", "ee", "उ", "u", "ऊ", "oo",
                "ऋ", "ri", "ॠ", "ri", "ऌ", "li", "ए", "e", "ऐ", "ai",
                "ओ", "o", "औ", "au", "ऍ", "e", "ऑ", "o", "ॲ", "a");

        // Devanagari matras
        putAll(MATRAS,
                "ा", "aa", "ि", "i", "ी", "ee", "ु", "u", "ू", "oo", "ृ", "ri",
                "ॄ", "ri", "ॢ", "li", "े", "e", "ै", "ai", "ो", "o", "ौ", "au");

        // Devanagari signs
        putAll(SIGNS, "ं", "n", "ँ", "n", "ः", "h", "ॐ", "om");

        // Telugu consonants
        putAll(CONSONANTS,
                "క", "k", "ఖ", "kh", "గ", "g", "ఘ", "gh", "ఙ", "ng",
                "చ", "ch", "ఛ", "chh", "జ", "j", "ఝ", "jh", "ఞ", "ny",
                "ట", "t", "ఠ", "th", "డ", "d", "ఢ", "dh", "ణ", "n",
                "త", "t", "థ", "th", "ద", "d", "ధ", "dh", "న", "n",
                "ప", "p", "ఫ", "ph", "బ", "b", "భ", "bh", "మ", "m",
                "య", "y", "ర", "r", "ఱ", "r", "ల", "l", "ళ", "l", "వ", "v",
                "శ", "sh", "ష", "sh", "స", "s", "హ", "h");

        // Telugu independent vowels
        putAll(VOWELS,
                "అ", "a", "ఆ", "aa", "ఇ", "i", "ఈ", "ee", "ఉ", "u", "ఊ", "oo",
                "ఋ", "ru", "ఎ", "e", "ఏ", "e", "ఐ", "ai",
                "ఒ", "o", "ఓ", "o", "ఔ", "au");

        // Telugu matras
        putAll(MATRAS,
                "ా", "aa", "ి", "i", "ీ", "ee", "ు", "u", "ూ", "oo", "ృ", "ru",
                "ె", "e", "ే", "e", "ై", "ai", "ొ", "o", "ో", "o", "ౌ", "au");

        // Telugu signs
        putAll(SIGNS, "ం", "n", "ః", "h");

        // Digits
        String deva = "०१२३४५६७८९";
        String telu = "౦౧౨౩౪౫౬౭౮౯";
        for (int i = 0; i < 10; i++) {
            DIGITS.put(deva.charAt(i), (char) ('0' + i));
            DIGITS.put(telu.charAt(i), (char) ('0' + i));
        }
    }

    private static void putAll(Map<Character, String> map, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(pairs[i].charAt(0), pairs[i + 1]);
        }
    }

    private Romanizer() {}

    public static String romanize(String input) {
        if (input == null || input.isEmpty()) return input;
        StringBuilder out = new StringBuilder(input.length());
        int i = 0;
        while (i < input.length()) {
            char c = input.charAt(i);
            if (Character.isWhitespace(c)) {
                out.append(c);
                i++;
                continue;
            }
            int start = i;
            while (i < input.length() && !Character.isWhitespace(input.charAt(i))) i++;
            out.append(romanizeToken(input.substring(start, i)));
        }
        return out.toString();
    }

    private static boolean isNative(char c) {
        Character.UnicodeBlock b = Character.UnicodeBlock.of(c);
        return b == Character.UnicodeBlock.DEVANAGARI
                || b == Character.UnicodeBlock.TELUGU;
    }

    private static boolean isVirama(char c) {
        return c == '्' || c == '్';
    }

    private static boolean isPunct(char c) {
        return "।॥.,!?;:()[]\"'-".indexOf(c) >= 0;
    }

    private static String romanizeToken(String token) {
        boolean hasNative = false;
        for (int k = 0; k < token.length(); k++) {
            if (isNative(token.charAt(k))) { hasNative = true; break; }
        }
        if (!hasNative) return token;

        StringBuilder sb = new StringBuilder();
        boolean pendingInherent = false;

        for (int k = 0; k < token.length(); k++) {
            char c = token.charAt(k);

            String cons = CONSONANTS.get(c);
            if (cons != null) {
                sb.append(cons).append('a');
                pendingInherent = true;
                continue;
            }
            String vowel = VOWELS.get(c);
            if (vowel != null) {
                sb.append(vowel);
                pendingInherent = false;
                continue;
            }
            String matra = MATRAS.get(c);
            if (matra != null) {
                dropInherent(sb, pendingInherent);
                sb.append(matra);
                pendingInherent = false;
                continue;
            }
            if (isVirama(c)) {
                dropInherent(sb, pendingInherent);
                pendingInherent = false;
                continue;
            }
            String sign = SIGNS.get(c);
            if (sign != null) {
                sb.append(sign);
                pendingInherent = false;
                continue;
            }
            Character digit = DIGITS.get(c);
            if (digit != null) {
                sb.append(digit);
                pendingInherent = false;
                continue;
            }
            if (c == '़') continue;
            if (isPunct(c)) dropInherent(sb, pendingInherent);
            sb.append(c);
            pendingInherent = false;
        }
        dropInherent(sb, pendingInherent);
        return sb.toString();
    }

    private static void dropInherent(StringBuilder sb, boolean pending) {
        if (pending && sb.length() > 0 && sb.charAt(sb.length() - 1) == 'a') {
            sb.deleteCharAt(sb.length() - 1);
        }
    }
}
