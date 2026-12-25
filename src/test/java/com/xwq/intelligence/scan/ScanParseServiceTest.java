package com.xwq.intelligence.scan;

import com.xwq.intelligence.scan.dto.ScanParseResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ScanParseService} 单元测试（纯函数，不落库）。
 */
class ScanParseServiceTest {

    /** Luhn 校验通过的 19 位卡号 */
    private static final String VALID_CARD_19 = "4532015112830366120";
    /** Luhn 校验不通过的 19 位数字 */
    private static final String INVALID_CARD_19 = "4532015112830366121";

    private ScanParseService scanParseService;

    @BeforeEach
    void setUp() {
        scanParseService = new ScanParseService();
    }

    @Test
    void wifi_isParsedWithSsidPasswordEncryptionAndHidden() {
        ScanParseResponse r = scanParseService.parse("WIFI:T:WPA;S:MyNet;P:pass123;H:false;;");

        assertEquals("WIFI", r.type());
        assertEquals("MyNet", r.title());
        assertEquals("MyNet", r.parsed().get("ssid"));
        assertEquals("pass123", r.parsed().get("password"));
        assertEquals("WPA", r.parsed().get("encryption"));
        assertEquals(Boolean.FALSE, r.parsed().get("hidden"));
        assertEquals("COPY", r.suggestedAction());
    }

    @Test
    void wifi_hiddenFlagIsParsedAsBoolean() {
        ScanParseResponse r = scanParseService.parse("WIFI:T:WPA2;S:HiddenNet;P:p;H:true;;");

        assertEquals("WIFI", r.type());
        assertEquals(Boolean.TRUE, r.parsed().get("hidden"));
        assertEquals("WPA2", r.parsed().get("encryption"));
    }

    @Test
    void url_isParsedWithUrlAndHost() {
        ScanParseResponse r = scanParseService.parse("https://example.com/a/b?x=1");

        assertEquals("URL", r.type());
        assertEquals("example.com", r.title());
        assertEquals("https://example.com/a/b?x=1", r.parsed().get("url"));
        assertEquals("example.com", r.parsed().get("host"));
        assertEquals("VAULT_ITEM", r.suggestedAction());
    }

    @Test
    void bankCard_isRecognizedWhenLuhnPasses() {
        ScanParseResponse r = scanParseService.parse(VALID_CARD_19);

        assertEquals("BANK_CARD", r.type());
        assertEquals("4532****6120", r.parsed().get("numberMasked"));
        assertEquals(19, r.parsed().get("length"));
        assertEquals("DOC_CARD", r.suggestedAction());
        assertFalse(r.parsed().toString().contains(VALID_CARD_19), "响应里不应出现完整卡号");
    }

    @Test
    void bankCard_isRejectedWhenLuhnFails() {
        ScanParseResponse r = scanParseService.parse(INVALID_CARD_19);

        assertEquals("EXPRESS", r.type(), "Luhn 不通过的 19 位数字不算银行卡");
        assertEquals(INVALID_CARD_19, r.parsed().get("number"));
        assertEquals("COPY", r.suggestedAction());
    }

    @Test
    void express_plainDigitsIsParsed() {
        ScanParseResponse r = scanParseService.parse("123456789012345");

        assertEquals("EXPRESS", r.type());
        assertEquals("123456789012345", r.parsed().get("number"));
        assertNull(r.parsed().get("carrier"), "纯数字猜不出承运商");
        assertEquals("COPY", r.suggestedAction());
    }

    @Test
    void express_carrierIsGuessedFromPrefix() {
        ScanParseResponse r = scanParseService.parse("SF1234567890123");

        assertEquals("EXPRESS", r.type());
        assertEquals("SF1234567890123", r.parsed().get("number"));
        assertEquals("顺丰速运", r.parsed().get("carrier"));
        assertEquals("COPY", r.suggestedAction());
    }

    @Test
    void unknownText_isParsedAsText() {
        ScanParseResponse r = scanParseService.parse("今天天气不错");

        assertEquals("TEXT", r.type());
        assertEquals("今天天气不错", r.parsed().get("text"));
        assertEquals("COPY", r.suggestedAction());
    }

    @Test
    void luhn_helperMatchesKnownValues() {
        assertTrue(ScanParseService.luhnValid(VALID_CARD_19));
        assertFalse(ScanParseService.luhnValid(INVALID_CARD_19));
        assertTrue(ScanParseService.luhnValid("4532015112830366"));
        assertFalse(ScanParseService.luhnValid("123456789012345"));
    }

    @Test
    void maskCard_keepsFirst4AndLast4() {
        assertEquals("4532****6120", ScanParseService.maskCard(VALID_CARD_19));
        assertNotNull(ScanParseService.maskCard("12345678"));
    }
}
