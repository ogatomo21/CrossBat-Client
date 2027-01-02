package net.ogatomo.crossbat
import org.junit.Assert.*
import org.junit.Test
class MobileNetworkPolicyTest {
    @Test fun consentAndScopeRequired() {
        assertTrue(MobileNetworkPolicy.enabled(true,true,true,true))
        assertFalse(MobileNetworkPolicy.enabled(false,true,true,true))
        assertFalse(MobileNetworkPolicy.enabled(true,false,true,true))
        assertFalse(MobileNetworkPolicy.enabled(true,true,false,true))
        assertFalse(MobileNetworkPolicy.enabled(true,true,true,false))
    }
    @Test fun carrierRejectsNumericOperatorIdentifiers(){
        assertNull(MobileNetworkPolicy.carrier("44051"))
        assertNull(MobileNetworkPolicy.carrier("310260"))
        assertNull(MobileNetworkPolicy.carrier("unknown"))
        assertEquals("KDDI",MobileNetworkPolicy.carrier(" KDDI "))
    }
    @Test fun simNameFallbackIsExplicitlyLabeled(){
        assertEquals("KDDI",MobileNetworkPolicy.carrierLabel("KDDI","UQ mobile","UQ"))
        assertEquals("UQ mobile（SIM）",MobileNetworkPolicy.carrierLabel("","UQ mobile","UQ"))
        assertEquals("UQ（SIM）",MobileNetworkPolicy.carrierLabel("44051","44051","UQ"))
        assertNull(MobileNetworkPolicy.carrierLabel(null,"44051","unknown"))
    }
    @Test fun measuredTechnologyMapping() {
        assertEquals("5G",MobileNetworkPolicy.technology(13,3))
        assertEquals("5G+",MobileNetworkPolicy.technology(20,5))
        assertEquals("4G+",MobileNetworkPolicy.technology(13,1))
        assertEquals("4G",MobileNetworkPolicy.technology(13))
        assertEquals("5G",MobileNetworkPolicy.technology(20))
        assertEquals("3G",MobileNetworkPolicy.technology(3))
        assertEquals("2G",MobileNetworkPolicy.technology(2))
        assertEquals("1x",MobileNetworkPolicy.technology(7))
        assertNull(MobileNetworkPolicy.technology(0))
    }
}
