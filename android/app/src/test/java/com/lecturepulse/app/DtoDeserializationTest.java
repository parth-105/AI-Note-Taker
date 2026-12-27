package com.lecturepulse.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.lecturepulse.app.data.model.AiNoteModels;
import com.lecturepulse.app.data.model.AuthModels;
import com.lecturepulse.app.data.model.HealthModels;
import com.lecturepulse.app.data.model.IntelligenceModels;
import com.lecturepulse.app.data.model.LearningGapModels;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.data.model.ObservationModels;

import org.junit.Test;

public class DtoDeserializationTest {

    private final Gson gson = new Gson();

    @Test
    public void authResponse_andFlatMe_parseCorrectly() {
        String loginJson = "{\"token\":\"jwt123\",\"user\":{\"id\":\"u1\",\"name\":\"Parth\",\"email\":\"p@test.edu\",\"role\":\"FACULTY\"}}";
        AuthModels.AuthResponse auth = gson.fromJson(loginJson, AuthModels.AuthResponse.class);
        assertEquals("jwt123", auth.token);
        assertEquals("u1", auth.user.id);
        assertEquals("FACULTY", auth.user.role);

        String meJson = "{\"id\":\"u2\",\"name\":\"Sanket\",\"email\":\"s@test.edu\",\"role\":\"STUDENT\"}";
        AuthModels.UserDto me = gson.fromJson(meJson, AuthModels.UserDto.class);
        assertEquals("u2", me.id);
        assertEquals("STUDENT", me.role);
    }

    @Test
    public void lectureDto_parsesOptionsAndStatus() {
        String json = "{\"_id\":\"65f000000000000000000001\",\"title\":\"DBMS Joins\",\"sessionCode\":\"CLI-A7K2\","
                + "\"status\":\"ACTIVE\",\"studentCount\":12,\"options\":{\"allowImages\":false,\"allowText\":true},"
                + "\"statistics\":{\"totalObservations\":18,\"participationCount\":10,\"observationTypeCounts\":{\"CONFUSION\":5}}}";
        LectureModels.LectureDto lec = gson.fromJson(json, LectureModels.LectureDto.class);
        assertTrue(lec.isActive());
        assertFalse(lec.allowsImages());
        assertTrue(lec.allowsText());
        assertEquals("CLI-A7K2", lec.sessionCode);
        assertEquals(18, lec.statistics.totalObservations);
    }

    @Test
    public void observationDto_handlesEmptyImageDefaults_andIdempotentHit() {
        String textOnly = "{\"_id\":\"o1\",\"id\":\"o1\",\"type\":\"NOTE\",\"effectiveType\":\"CONFUSION\","
                + "\"text\":\"lost on B+ tree split\",\"elapsedSec\":255,\"isDuplicate\":false,"
                + "\"image\":{\"type\":\"\",\"mime\":\"\",\"storage\":\"\",\"ocrStatus\":\"skipped\",\"ocrConfidence\":null}}";
        ObservationModels.ObservationDto obs = gson.fromJson(textOnly, ObservationModels.ObservationDto.class);
        assertEquals("CONFUSION", obs.getResolvedType());
        assertFalse(obs.hasImage());
        assertFalse(obs.hasOcrText());

        String fresh = "{\"observation\":" + textOnly + ",\"clusters\":[],\"insights\":[]}";
        ObservationModels.ObservationSubmitResponse r1 = gson.fromJson(fresh, ObservationModels.ObservationSubmitResponse.class);
        assertFalse(r1.isIdempotentHit());
        assertNotNull(r1.clusters);

        String retry = "{\"observation\":" + textOnly + ",\"duplicate\":true}";
        ObservationModels.ObservationSubmitResponse r2 = gson.fromJson(retry, ObservationModels.ObservationSubmitResponse.class);
        assertTrue(r2.isIdempotentHit());
        assertNull(r2.clusters);
    }

    @Test
    public void analyticsAndInsights_parseCorrectly() {
        String json = "{\"lectureId\":\"l1\",\"status\":\"ACTIVE\",\"activeParticipants\":8,"
                + "\"counts\":{\"lectureId\":\"l1\",\"onlineStudents\":6,\"totalParticipants\":10,\"totalObservations\":15,\"byType\":{\"CONFUSION\":4,\"QUESTION\":3}},"
                + "\"timeline\":[{\"bucket\":0,\"minute\":0,\"startSec\":0,\"endSec\":60,\"count\":4,\"uniqueStudents\":3,\"types\":{\"CONFUSION\":2}}],"
                + "\"insights\":[{\"_id\":\"i1\",\"type\":\"CONFUSION_SPIKE\",\"title\":\"Spike\",\"description\":\"desc\","
                + "\"evidence\":{\"observationIds\":[\"o1\"],\"participantCount\":5,\"elapsedSecRange\":{\"start\":10,\"end\":90}}}]}";
        IntelligenceModels.AnalyticsResponse a = gson.fromJson(json, IntelligenceModels.AnalyticsResponse.class);
        assertEquals(6, a.counts.onlineStudents);
        assertEquals(4, a.counts.getTypeCount("CONFUSION"));
        assertEquals(2, a.timeline.get(0).typeCount("CONFUSION"));
        assertEquals(90, a.insights.get(0).evidence.elapsedSecRange.end);
    }

    @Test
    public void aiQuery_note_andLearningGaps_parseCorrectly() {
        String aiJson = "{\"answer\":\"Students asked about indexing.\",\"provider\":\"groq\",\"model\":\"openai/gpt-oss-20b\","
                + "\"generationError\":null,\"evidence\":{\"observationCount\":4,\"materialChunkCount\":2,"
                + "\"observations\":[{\"_id\":\"o1\",\"type\":\"NOTE\",\"effectiveType\":\"QUESTION\",\"text\":\"Why B+?\",\"elapsedSec\":120,\"score\":0.88}],"
                + "\"materials\":[{\"materialId\":\"m1\",\"materialName\":\"dbms.pdf\",\"format\":\"pdf\",\"pageIndex\":3,\"text\":\"B+ trees...\",\"score\":0.75}]}}";
        AiNoteModels.AiQueryResponse ai = gson.fromJson(aiJson, AiNoteModels.AiQueryResponse.class);
        assertEquals("groq", ai.provider);
        assertEquals("QUESTION", ai.evidence.observations.get(0).getResolvedType());
        assertEquals(3, ai.evidence.materials.get(0).pageIndex);

        String gapJson = "{\"gaps\":[{\"clusterId\":\"c1\",\"label\":\"Normalization\",\"participantCount\":4,\"priority\":\"high\",\"reason\":\"High-participant cluster you did not contribute to\"}],"
                + "\"evidenceProfile\":{\"participationCount\":3,\"duplicateCount\":1,\"understandingClaim\":\"not-assessed\",\"policy\":\"Evidence only. Notes do not prove understanding.\"}}";
        LearningGapModels.LearningGapsResponse g = gson.fromJson(gapJson, LearningGapModels.LearningGapsResponse.class);
        assertEquals("high", g.gaps.get(0).priority);
        assertEquals("not-assessed", g.evidenceProfile.understandingClaim);
    }

    @Test
    public void doclingStatusAndUpdate_parseCorrectly() {
        String statusJson = "{\"enabled\":true,\"configuredUrl\":\"https://demo.trycloudflare.com\",\"source\":\"db\",\"reachable\":true}";
        HealthModels.DoclingStatusResponse st = gson.fromJson(statusJson, HealthModels.DoclingStatusResponse.class);
        assertTrue(st.enabled);
        assertEquals("https://demo.trycloudflare.com", st.configuredUrl);
        assertEquals("db", st.source);
        assertTrue(st.reachable);

        String putJson = "{\"ok\":true,\"doclingUrl\":\"https://new-tunnel.trycloudflare.com\"}";
        HealthModels.DoclingUrlResponse put = gson.fromJson(putJson, HealthModels.DoclingUrlResponse.class);
        assertTrue(put.ok);
        assertEquals("https://new-tunnel.trycloudflare.com", put.doclingUrl);
    }
}
