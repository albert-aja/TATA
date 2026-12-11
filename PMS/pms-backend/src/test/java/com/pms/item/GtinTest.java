package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GtinTest {

    @Test void acceptsValidGtinsOfEveryAllowedLength() {
        assertThat(Gtin.isValid("96385074")).isTrue();          // GTIN-8
        assertThat(Gtin.isValid("036000291452")).isTrue();      // GTIN-12 (UPC-A)
        assertThat(Gtin.isValid("4006381333931")).isTrue();     // GTIN-13 (EAN-13)
        assertThat(Gtin.isValid("14006381333938")).isTrue();    // GTIN-14 (case wrapper of the EAN above)
    }

    @Test void rejectsWrongCheckDigit() {
        assertThat(Gtin.isValid("96385075")).isFalse();
        assertThat(Gtin.isValid("4006381333930")).isFalse();
    }

    @Test void rejectsNonDigitsAndWrongLengths() {
        assertThat(Gtin.isValid("4006381333A31")).isFalse();
        assertThat(Gtin.isValid("123456789")).isFalse();
        assertThat(Gtin.isValid("1234567")).isFalse();
        assertThat(Gtin.isValid("123456789012345")).isFalse();
        assertThat(Gtin.isValid("")).isFalse();
        assertThat(Gtin.isValid(null)).isFalse();
    }
}
