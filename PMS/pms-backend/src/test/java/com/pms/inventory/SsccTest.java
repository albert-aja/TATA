package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SsccTest extends PostgresIT {

    @Autowired JdbcTemplate jdbc;

    @Test void checkDigitFollowsGs1Mod10() {
        assertThat(Sscc.checkDigit("400638133393")).isEqualTo(1);   // GTIN-13 4006381333931
        assertThat(Sscc.checkDigit("0614141000000001")).isBetween(0, 9);
        assertThat(Sscc.isValid("400638133393100000".substring(0, 0) + "000000000000000000")).isTrue(); // all zeros: sum 0 → check 0
    }

    @Test void generatedCodesAreEighteenDigitsWithPrefixAndValidCheckDigitAndUnique() {
        Sscc sscc = new Sscc(jdbc, "0614141");
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String code = sscc.next();
            assertThat(code).hasSize(18).startsWith("00614141");
            assertThat(Sscc.isValid(code)).as(code).isTrue();
            assertThat(seen.add(code)).as("unique " + code).isTrue();
        }
    }

    @Test void aWrongCheckDigitIsInvalid() {
        String code = new Sscc(jdbc, "0614141").next();
        int bad = (code.charAt(17) - '0' + 1) % 10;
        assertThat(Sscc.isValid(code.substring(0, 17) + bad)).isFalse();
        assertThat(Sscc.isValid("123")).isFalse();
    }

    @Test void theCompanyPrefixMustBeSevenToTenDigits() {
        assertThatThrownBy(() -> new Sscc(jdbc, "12345")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new Sscc(jdbc, "abcdefg")).isInstanceOf(IllegalStateException.class);
        assertThat(new Sscc(jdbc, "1234567890").next()).hasSize(18);
    }
}
