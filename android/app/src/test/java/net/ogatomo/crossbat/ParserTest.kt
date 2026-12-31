package net.ogatomo.crossbat
import org.junit.Assert.assertEquals
import org.junit.Test
class ParserTest{
    @Test fun values(){
        assertEquals(90061023L to 123.4,Parser.parse(sequenceOf(" Screen on: 1d 1h 1m 1s 23ms (20%) 1x"," Capacity: 5100, Computed drain: 123.4, actual drain: 135")))
    }
    @Test fun unknown(){
        assertEquals(null to null,Parser.parse(sequenceOf("Permission Denial","Screen on: unknown","UID 101: 42")))
    }
    @Test fun overflowDoesNotBreakValidRemainingData(){
        assertEquals(null to 12.5,Parser.parse(sequenceOf("Screen on: 9223372036854775807d","Computed drain: 12.5")))
        assertEquals(1000L to null,Parser.parse(sequenceOf("Screen on: 1s","Computed drain: "+"9".repeat(400))))
    }
    @Test fun zero(){
        assertEquals(0L to null,Parser.parse(sequenceOf("Screen on: 0ms")))
    }
}
