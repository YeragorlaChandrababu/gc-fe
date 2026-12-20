package com.gullycricket.app

import com.gullycricket.app.data.ApiError
import com.gullycricket.app.data.invalidRefresh
import org.junit.Assert.*
import org.junit.Test

class SessionRecoveryTest {
    @Test fun keepCredentialsOnTransientRefreshFailures(){
        for(error in listOf(java.net.SocketTimeoutException(),java.io.IOException(),ApiError(429),ApiError(503),ApiError(401))){
            assertFalse(invalidRefresh(error))
        }
        assertTrue(invalidRefresh(ApiError(401,"INVALID_SESSION")))
    }
    @Test fun downsamplePhonePhotosBeforeDecoding(){
        assertEquals(1,uploadSample(900,1200))
        assertEquals(4,uploadSample(4032,3024))
        assertEquals(8,uploadSample(6000,8000))
    }
}
