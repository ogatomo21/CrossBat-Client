package net.ogatomo.crossbat

import org.junit.Assert.*
import org.junit.Test

class ReleaseUpdatePolicyTest {
    @Test fun semverMatchesReleaseWorkflow(){
        assertEquals(1000L,ReleaseUpdatePolicy.code("v0.1.0"))
        assertEquals(1001L,ReleaseUpdatePolicy.code("v0.1.1"))
        assertEquals(1001L,ReleaseUpdatePolicy.code("0.1.1"))
        assertEquals(255255999L,ReleaseUpdatePolicy.code("v255.255.999"))
        listOf("v0.0.0","v1.02.3","v256.1.1","v1.256.1","v1.2.1000","v0.1.1-beta","v1.1.1/evil").forEach{
            assertNull(it,ReleaseUpdatePolicy.code(it))
        }
    }
    @Test fun exactChecksumOnly(){
        val hash="a".repeat(64)
        assertEquals(hash,ReleaseUpdatePolicy.expectedHash("$hash  CrossBat-Android.apk\n"))
        assertEquals(hash,ReleaseUpdatePolicy.expectedHash("$hash  CrossBat-Android.apk\r\n"))
        for(s in listOf("$hash  CrossBat-Android.apk.bak","$hash  CrossBat-Android.apk\n$hash  CrossBat-Android.apk","abc  CrossBat-Android.apk")){
            try{ReleaseUpdatePolicy.expectedHash(s);fail("must reject invalid checksum")}catch(_:java.io.IOException){}
        }
    }
    @Test fun restrictRedirects(){
        assertTrue(ReleaseUpdatePolicy.validRedirect("https://release-assets.githubusercontent.com/blob?sig=test"))
        assertTrue(ReleaseUpdatePolicy.validRedirect("https://objects.githubusercontent.com/blob"))
        listOf("http://release-assets.githubusercontent.com/blob","https://release-assets.githubusercontent.com.evil.example/blob","https://user@release-assets.githubusercontent.com/blob","https://release-assets.githubusercontent.com:444/blob","https://github.com/blob").forEach{
            assertFalse(it,ReleaseUpdatePolicy.validRedirect(it))
        }
    }
}
