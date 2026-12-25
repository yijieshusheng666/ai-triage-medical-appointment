package com.aitriage.common;

import java.time.LocalDate;
import java.time.Period;
import java.util.regex.Pattern;

public final class IdCardUtils {

    private static final int[] WEIGHTS = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
    private static final char[] CHECK_CODES = {'1', '0', 'X', '9', '8', '7', '6', '5', '4', '3', '2'};
    private static final Pattern ID_PATTERN = Pattern.compile("^\\d{17}[\\dXx]$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    private IdCardUtils() {
    }

    public static boolean isValid(String idCard) {
        if (idCard == null || !ID_PATTERN.matcher(idCard).matches()) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < 17; i++) {
            sum += (idCard.charAt(i) - '0') * WEIGHTS[i];
        }
        char expected = CHECK_CODES[sum % 11];
        return Character.toUpperCase(idCard.charAt(17)) == expected && birthDate(idCard) != null;
    }

    public static LocalDate birthDate(String idCard) {
        if (idCard == null || idCard.length() != 18) {
            return null;
        }
        try {
            int year = Integer.parseInt(idCard.substring(6, 10));
            int month = Integer.parseInt(idCard.substring(10, 12));
            int day = Integer.parseInt(idCard.substring(12, 14));
            LocalDate date = LocalDate.of(year, month, day);
            return date.isAfter(LocalDate.now()) ? null : date;
        } catch (Exception ex) {
            return null;
        }
    }

    public static String gender(String idCard) {
        if (idCard == null || idCard.length() != 18) {
            return null;
        }
        int genderDigit = idCard.charAt(16) - '0';
        return genderDigit % 2 == 1 ? "MALE" : "FEMALE";
    }

    public static Integer age(String idCard, LocalDate today) {
        LocalDate birth = birthDate(idCard);
        return birth == null ? null : Period.between(birth, today).getYears();
    }

    public static boolean isValidPhone(String phone) {
        return phone != null && PHONE_PATTERN.matcher(phone).matches();
    }

    public static String maskIdCard(String idCard) {
        if (idCard == null || idCard.length() < 10) {
            return idCard;
        }
        return idCard.substring(0, 6) + "********" + idCard.substring(idCard.length() - 4);
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
