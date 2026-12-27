package com.lecturepulse.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.lecturepulse.app.ui.common.MarkdownRenderer;

import org.junit.Test;

public class MarkdownHighlightTest {

    @Test
    public void detectsClassmateSignalsWithConfusionPriority() {
        String mixed = "Classmate Confusion & Question: 1 distinct student noted: \"I do not understand Transparency\" [CONFUSION @ 03:19].";
        assertEquals("CONFUSION", MarkdownRenderer.detectClassmateSignal(mixed));

        assertEquals("IMPORTANT", MarkdownRenderer.detectClassmateSignal("Classmate Important: File method (4 distinct students)"));
        assertEquals("IMPORTANT", MarkdownRenderer.detectClassmateSignal("File method was marked as important [IMPORTANT @ 04:02]"));
        assertEquals("QUESTION", MarkdownRenderer.detectClassmateSignal("Remote service [QUESTION @ 04:28]"));
        assertEquals("QUESTION", MarkdownRenderer.detectClassmateSignal("Remote service QUESTION • 04:28"));
        assertEquals("CONFUSION", MarkdownRenderer.detectClassmateSignal("Transparency CONFUSION • 03:19"));
        assertEquals("EXAMPLE", MarkdownRenderer.detectClassmateSignal("Classmate Example: NFS mount [EXAMPLE @ 07:10]"));
        assertNull(MarkdownRenderer.detectClassmateSignal("Unstructured File: Sequence of bytes [p.2]."));
        assertNull(MarkdownRenderer.detectClassmateSignal("Highlighted by Classmates"));
    }

    @Test
    public void formatsInlineSignalPillTextCleanly() {
        assertEquals("CONFUSION • 03:19", MarkdownRenderer.formatSignalPillText("confusion", "03:19"));
        assertEquals("IMPORTANT • 04:02", MarkdownRenderer.formatSignalPillText("IMPORTANT", "04:02"));
        assertEquals("QUESTION", MarkdownRenderer.formatSignalPillText("question", null));
    }
}
