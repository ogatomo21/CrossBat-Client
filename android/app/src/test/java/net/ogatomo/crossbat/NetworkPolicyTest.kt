package net.ogatomo.crossbat
import org.junit.Assert.*
import org.junit.Test
class NetworkPolicyTest {
    @Test fun validatesOnlyCurrentUtf8Names() {
        assertEquals("Home",NetworkPolicy.normalizeSsid("\"Home\""))
        assertEquals("自宅",NetworkPolicy.normalizeSsid("\"自宅\""))
        assertEquals("a".repeat(32),NetworkPolicy.normalizeSsid("\""+"a".repeat(32)+"\""))
        for(value in listOf(null,"","<unknown ssid>","\"<unknown ssid>\"","\"\"","abc123","\"a\nb\"","\"a\u0085b\"","\""+"あ".repeat(11)+"\"")) assertNull(NetworkPolicy.normalizeSsid(value))
    }
    @Test fun selectedFieldsAreTheOnlyVisibleMeasurements() {
        val fields=listOf("level","status","plugged","temperatureC","wifi","cell")
        for(mask in 0 until (1 shl fields.size)){
            val selected=fields.filterIndexed{index,_-> (mask and (1 shl index))!=0}.toSet()
            for(field in fields) assertEquals(field in selected,NetworkPolicy.fieldSelected(selected,field))
        }
    }
    @Test fun metadataUsesBoundedNonEmptyStrings(){
        assertEquals("Pixel 9a",NetworkPolicy.metadataValue(" Pixel 9a "))
        assertEquals("16",NetworkPolicy.metadataValue("16"))
        assertNull(NetworkPolicy.metadataValue("unknown"))
        assertNull(NetworkPolicy.metadataValue("a".repeat(129)))
        assertNull(NetworkPolicy.metadataValue("a\nb"))
        assertNull(NetworkPolicy.metadataValue(""))
    }
    @Test fun networkVisibilityRequiresCorrespondingSelectedField() {
        assertFalse(NetworkPolicy.fieldSelected(emptySet(),"wifi"))
        assertFalse(NetworkPolicy.fieldSelected(setOf("level","cell"),"wifi"))
        assertTrue(NetworkPolicy.fieldSelected(setOf("wifi"),"wifi"))
        assertFalse(NetworkPolicy.fieldSelected(setOf("wifi"),"cell"))
        assertTrue(NetworkPolicy.fieldSelected(setOf("cell"),"cell"))
        assertTrue(NetworkPolicy.fieldSelected(setOf("mobile"),"cell"))
    }
    @Test fun requiresEverySsidCondition() {
        for(mask in 0..31) {
            val bits=(0..4).map{(mask and (1 shl it))!=0}
            assertEquals(mask==31,NetworkPolicy.canAttachSsid(bits[0],bits[1],bits[2],bits[3],bits[4]))
        }
    }
}
