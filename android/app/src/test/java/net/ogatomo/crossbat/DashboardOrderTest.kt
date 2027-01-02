package net.ogatomo.crossbat

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardOrderTest {
    data class Device(val id: String, val name: String)
    private val items = listOf(Device("one", "Pixel"), Device("two", "Surface"), Device("own", "Pixel"), Device("four", "Router"))

    @Test fun ownDeviceFirstAndOtherOrderPreserved() {
        assertEquals(listOf("own", "one", "two", "four"), prioritizeOwnDevice(items, "own", Device::id).map { it.id })
    }

    @Test fun unknownOrUnlinkedDoesNotReorder() {
        assertEquals(items, prioritizeOwnDevice(items, null, Device::id))
        assertEquals(items, prioritizeOwnDevice(items, "missing", Device::id))
    }

    @Test fun emptyListRemainsEmpty() {
        assertEquals(emptyList<Device>(), prioritizeOwnDevice(emptyList(), "own", Device::id))
    }
}
