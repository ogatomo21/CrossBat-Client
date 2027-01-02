package net.ogatomo.crossbat

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray

class ReleaseUpdatePolicyTest {
    @Test fun semverMatchesReleaseWorkflow(){
        assertEquals(1000L,ReleaseUpdatePolicy.code("v0.1.0"))
        assertEquals(1001L,ReleaseUpdatePolicy.code("v0.1.1"))
        assertEquals(1001L,ReleaseUpdatePolicy.code("0.1.1"))
        assertEquals(1002L,ReleaseUpdatePolicy.code("v0.1.2a"))
        assertEquals(255255999L,ReleaseUpdatePolicy.code("v255.255.999"))
        listOf("v0.0.0","v0.1.3w","v0.1.2i","v0.1.0m","v0.1.2A","v1.02.3","v256.1.1","v1.256.1","v1.2.1000","v0.1.1-beta","v1.1.1/evil").forEach{
            assertNull(it,ReleaseUpdatePolicy.code(it))
        }
    }
    @Test fun selectHighestCompleteAndroidRelease(){
        fun release(tag:String, vararg names:String, prerelease:Boolean=false):JSONObject =
            JSONObject().put("tag_name",tag).put("draft",false).put("prerelease",prerelease)
                .put("assets",JSONArray(names.map{ name -> JSONObject().put("name",name)
                    .put("state","uploaded").put("size",100).put("browser_download_url",ReleaseUpdatePolicy.asset(tag,name)) }))
        val apk=ReleaseUpdatePolicy.APK
        val sums=ReleaseUpdatePolicy.SUMS
        val releases=JSONArray(listOf(
            release("v0.9.0w",apk,sums),
            release("v0.8.0i",apk,sums),
            release("v0.7.0a",apk,sums,prerelease=true),
            release("v0.6.0a",apk),
            release("v0.5.0",apk,sums), // incomplete all-platform release
            release("v0.1.2a",apk,sums),
            release("v0.1.1",apk,sums,"CrossBat-Windows-x64.msi","CrossBat-Windows-x64.zip")
        )).toString()
        val selected=ReleaseUpdatePolicy.select(releases,1000)
        assertEquals("0.1.2",selected?.version)
        assertEquals(1002L,selected?.code)
        assertEquals(ReleaseUpdatePolicy.asset("v0.1.2a",apk),selected?.apk)
        assertNull(ReleaseUpdatePolicy.select(releases,1002))
    }
    @Suppress("DEPRECATION")
    @Test fun legacyAndroidArchiveCollectsSigningInfoWithBothFlags(){
        val modern=android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val legacy=android.content.pm.PackageManager.GET_SIGNATURES
        for(api in 28..30) assertEquals(modern or legacy,ReleaseUpdatePolicy.archiveSignatureFlags(api))
        for(api in listOf(31,32,33,37)) assertEquals(modern,ReleaseUpdatePolicy.archiveSignatureFlags(api))
    }
    @Test fun archiveSignerMustExactlyMatchAndCannotBeMissingMultipleOrRotated(){
        val expected="a".repeat(64); val other="b".repeat(64)
        assertTrue(ReleaseUpdatePolicy.matchesExpectedSigner(listOf(expected),false,false,expected))
        for(bad in listOf(null, emptyList(), listOf(other),listOf(expected,other),listOf(expected,expected))){
            assertFalse(ReleaseUpdatePolicy.matchesExpectedSigner(bad,false,false,expected))
        }
        assertFalse(ReleaseUpdatePolicy.matchesExpectedSigner(listOf(expected),true,false,expected))
        assertFalse(ReleaseUpdatePolicy.matchesExpectedSigner(listOf(expected),false,true,expected))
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
    @Test fun metadataValidatedAgainBeforeDownload() {
        val tag="v0.1.2a"
        val release=ReleaseUpdatePolicy.Release("0.1.2",1002,ReleaseUpdatePolicy.asset(tag,ReleaseUpdatePolicy.APK),32,ReleaseUpdatePolicy.asset(tag,ReleaseUpdatePolicy.SUMS),80)
        assertTrue(ReleaseUpdatePolicy.validRelease(release,1001))
        assertFalse(ReleaseUpdatePolicy.validRelease(release,1002))
        for(invalid in listOf(release.copy(apk="https://example.com/a.apk"),release.copy(sums="https://example.com/sums"),
            release.copy(version="0.1.3"),release.copy(code=1003),release.copy(size=0),release.copy(size=ReleaseUpdatePolicy.MAX_APK+1),
            release.copy(sumSize=0),release.copy(sumSize=16385))){
            assertFalse(ReleaseUpdatePolicy.validRelease(invalid,1001))
        }
    }
    @Test fun savedFileDigestMustMatchEvenWhenSizeIsUnchanged() {
        val attributes=if(java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
            arrayOf(java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")))
        else emptyArray()
        val dir=java.nio.file.Files.createTempDirectory("crossbat-test-",*attributes)
        val file=dir.resolve("synthetic.apk").toFile()
        try {
            val first=byteArrayOf(1,2,3)
            val digest=java.security.MessageDigest.getInstance("SHA-256").digest(first).joinToString(""){"%02x".format(it.toInt() and 255)}
            file.writeBytes(first)
            assertTrue(ReleaseUpdatePolicy.fileDigestMatches(file,3,digest))
            file.writeBytes(byteArrayOf(1,2,4))
            assertFalse(ReleaseUpdatePolicy.fileDigestMatches(file,3,digest))
            assertFalse(ReleaseUpdatePolicy.fileDigestMatches(file,4,digest))
            assertFalse(ReleaseUpdatePolicy.fileDigestMatches(file,0,digest))
        } finally {
            try { java.nio.file.Files.deleteIfExists(file.toPath()) }
            finally { java.nio.file.Files.deleteIfExists(dir) }
        }
    }
    @Test fun installerMustBeUniqueEnabledExportedSystemActivity() {
        val candidate=ReleaseUpdatePolicy.InstallerCandidate("oem.installer","Install",android.content.pm.ApplicationInfo.FLAG_SYSTEM,true)
        val updated=candidate.copy(flags=android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)
        val thirdParty=candidate.copy(packageName="third.party",flags=0)
        assertEquals(candidate, ReleaseUpdatePolicy.uniqueSystemInstaller(listOf(candidate,thirdParty)))
        assertEquals(updated, ReleaseUpdatePolicy.uniqueSystemInstaller(listOf(updated)))
        assertEquals(candidate, ReleaseUpdatePolicy.uniqueSystemInstaller(listOf(candidate,candidate)))
        assertNull(ReleaseUpdatePolicy.uniqueSystemInstaller(listOf(thirdParty)))
        assertNull(ReleaseUpdatePolicy.uniqueSystemInstaller(listOf(candidate.copy(available=false))))
        assertNull(ReleaseUpdatePolicy.uniqueSystemInstaller(listOf(candidate,candidate.copy(className="Other"))))
        assertNull(ReleaseUpdatePolicy.uniqueSystemInstaller(emptyList()))
    }
    @Test fun callbackMustMatchSessionNonceAndPackage(){
        val nonce="random-session-identifier"
        val pkg="net.ogatomo.crossbat"
        assertTrue(UpdateInstallPolicy.callbackMatches(123,nonce,123,"123",nonce,pkg,pkg))
        assertTrue(UpdateInstallPolicy.callbackMatches(123,nonce,123,"123",nonce,null,pkg))
        assertFalse(UpdateInstallPolicy.callbackMatches(123,nonce,124,"123",nonce,pkg,pkg))
        assertFalse(UpdateInstallPolicy.callbackMatches(123,nonce,123,"124",nonce,pkg,pkg))
        assertFalse(UpdateInstallPolicy.callbackMatches(123,nonce,123,"123","wrong",pkg,pkg))
        assertFalse(UpdateInstallPolicy.callbackMatches(123,nonce,123,"123",nonce,"other.app",pkg))
        assertFalse(UpdateInstallPolicy.callbackMatches(-1,nonce,-1,"-1",nonce,pkg,pkg))
    }
    @Test fun confirmationCanOnlyReferenceOwnSessionAndKnownAction(){
        val action=UpdateInstallPolicy.confirmationAction(29)
        assertTrue(UpdateInstallPolicy.confirmationMatches(29,42,42,action,"system.installer",null))
        assertTrue(UpdateInstallPolicy.confirmationMatches(29,42,42,action,null,"system.installer"))
        assertFalse(UpdateInstallPolicy.confirmationMatches(29,42,43,action,"system.installer",null))
        assertFalse(UpdateInstallPolicy.confirmationMatches(29,42,42,"android.intent.action.VIEW","system.installer",null))
        assertFalse(UpdateInstallPolicy.confirmationMatches(29,42,42,action,null,null))
        assertFalse(UpdateInstallPolicy.confirmationMatches(29,42,42,action,"system.installer","other.app"))
    }
    @Test fun android9UsesPermissionsActionAndLaterVersionsUseInstallAction(){
        val old="android.content.pm.action.CONFIRM_PERMISSIONS"
        val modern="android.content.pm.action.CONFIRM_INSTALL"
        assertTrue(UpdateInstallPolicy.confirmationMatches(28,42,42,old,"system.installer",null))
        assertFalse(UpdateInstallPolicy.confirmationMatches(28,42,42,modern,"system.installer",null))
        for(api in listOf(29,30,31,33,35,36,37)){
            assertTrue(UpdateInstallPolicy.confirmationMatches(api,42,42,modern,"system.installer",null))
            assertFalse(UpdateInstallPolicy.confirmationMatches(api,42,42,old,"system.installer",null))
        }
    }
    @Test fun sessionReadbackMustMatchExactBytes(){
        val valid=byteArrayOf(1,2,3)
        val expected=java.security.MessageDigest.getInstance("SHA-256").digest(valid).joinToString(""){"%02x".format(it.toInt() and 255)}
        assertTrue(ReleaseUpdatePolicy.streamDigestMatches(valid.inputStream(),3,expected))
        assertFalse(ReleaseUpdatePolicy.streamDigestMatches(byteArrayOf(1,2,4).inputStream(),3,expected))
        assertFalse(ReleaseUpdatePolicy.streamDigestMatches(byteArrayOf(1,2).inputStream(),3,expected))
        assertFalse(ReleaseUpdatePolicy.streamDigestMatches(byteArrayOf(1,2,3,4).inputStream(),3,expected))
    }
}
