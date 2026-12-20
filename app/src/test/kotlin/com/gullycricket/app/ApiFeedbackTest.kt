package com.gullycricket.app

import com.gullycricket.app.data.ApiError
import org.junit.Assert.*
import org.junit.Test

class ApiFeedbackTest {
    @Test fun releaseFeedbackAvoidsTechnicalDetails(){
        for(status in listOf(400,401,403,409,429,500,503,599)){
            val message=ApiError(status,"private-user-data").userMessage()
            assertTrue(message.isNotBlank())
            assertFalse(message.contains(status.toString()) || message.contains("HTTP") || message.contains("private"))
        }
        assertTrue(ApiError(409,"SYNC_CONFLICT").userMessage().contains("deliveries"))
    }
    @Test fun knownErrorsProvideGuidanceAndUnknownDetailsStayPrivate(){
        assertTrue(ApiError(401,"INVALID_CREDENTIALS").feedbackText().contains("password"))
        assertTrue(ApiError(413).feedbackText().contains("smaller"))
        assertFalse(ApiError(500,"private-user-data").feedbackText().contains("private"))
        assertTrue(ApiError(429).feedbackText().contains("Wait"))
    }

    @Test fun diagnosticLabelsAreAllowlisted(){
        Diagnostics.clear()
        Diagnostics.record(Area.REFRESH,Outcome.RESPONSE,409,method="GET",code="STATE_CONFLICT")
        assertTrue(Diagnostics.entries.value.first().contains("GET STATE_CONFLICT"))
        Diagnostics.record(Area.ACTION,Outcome.INVALID,method="private",code="private")
        assertFalse(Diagnostics.entries.value.first().contains("private"))
    }
}
