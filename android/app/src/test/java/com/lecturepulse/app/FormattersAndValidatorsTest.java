package com.lecturepulse.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lecturepulse.app.core.SessionCodeFormatter;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.core.Validators;

import org.junit.Test;

public class FormattersAndValidatorsTest {

    @Test
    public void sessionCodeFormatter_normalizesAndValidates() {
        assertEquals("CLI-A7K2", SessionCodeFormatter.normalizeForSubmit("a7k2"));
        assertEquals("CLI-A7K2", SessionCodeFormatter.normalizeForSubmit("cli-a7k2"));
        assertEquals("CLI-A7K2", SessionCodeFormatter.normalizeForSubmit(" CLI A7K2 "));
        assertTrue(SessionCodeFormatter.isValidCode("CLI-A7K2"));
        assertFalse(SessionCodeFormatter.isValidCode("CLI-12"));
        assertFalse(SessionCodeFormatter.isValidCode("BAD-A7K2"));
    }

    @Test
    public void timeFormatter_formatsElapsedAndClamps() {
        assertEquals("00:00", TimeFormatter.formatElapsed(-10));
        assertEquals("04:15", TimeFormatter.formatElapsed(255));
        assertEquals("1:05:02", TimeFormatter.formatElapsed(3902));
        assertEquals("24:00:00", TimeFormatter.formatElapsed(999999));
    }

    @Test
    public void timeFormatter_formatsBytes() {
        assertEquals("512 B", TimeFormatter.formatBytes(512));
        assertEquals("2.0 KB", TimeFormatter.formatBytes(2048));
        assertEquals("1.5 MB", TimeFormatter.formatBytes(1572864));
    }

    @Test
    public void validators_matchBackendRules() {
        assertTrue(Validators.isValidEmail("parth@example.com"));
        assertFalse(Validators.isValidEmail("not-an-email"));
        assertTrue(Validators.isValidPassword("123456"));
        assertFalse(Validators.isValidPassword("12345"));
        assertTrue(Validators.isValidObjectId("65f0a1b2c3d4e5f60718293a"));
        assertFalse(Validators.isValidObjectId("65F0A1B2C3D4E5F60718293A"));
        assertFalse(Validators.isValidObjectId("short"));
        assertTrue(Validators.isValidQuestion("What is ACID?"));
        assertFalse(Validators.isValidQuestion("   "));
        assertTrue(Validators.isValidServerUrl("http://10.0.2.2:4000"));
        assertFalse(Validators.isValidServerUrl("ftp://invalid"));
        assertTrue(Validators.isValidDoclingUrl("https://abc-xyz.trycloudflare.com"));
        assertTrue(Validators.isValidDoclingUrl("http://localhost:8000"));
        assertFalse(Validators.isValidDoclingUrl("http://insecure.example.com"));
        assertFalse(Validators.isValidDoclingUrl("https://"));
        assertFalse(Validators.isValidDoclingUrl("not-a-url"));
    }
}
