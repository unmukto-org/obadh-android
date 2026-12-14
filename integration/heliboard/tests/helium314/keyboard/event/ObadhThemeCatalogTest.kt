package helium314.keyboard.event

import helium314.keyboard.latin.obadh.ObadhColors
import org.junit.Assert.*
import org.junit.Test

class ObadhThemeCatalogTest {
    @Test fun solidReferenceColorsDoNotDriftWithSystemAppearance() {
        val expected = mapOf("red" to 0xffc62828.toInt(), "green" to 0xff43a047.toInt(), "blue" to 0xff1565c0.toInt(), "classic_light" to 0xffe8eaed.toInt(), "classic_dark" to 0xff292e33.toInt())
        expected.forEach { (name, background) ->
            assertEquals(background, ObadhColors.palette(name,false).background)
            assertEquals(ObadhColors.palette(name,false), ObadhColors.palette(name,true))
        }
        assertEquals(0xff1f1f1f.toInt(),ObadhColors.palette("dark",false).actionText)
        assertEquals(0xffea6671.toInt(), ObadhColors.palette("light_gradient_1", false).accent)
    }
    @Test fun gradientCatalogHasStableIdsAndDrawableSafeStops() {
        val themes=ObadhColors.catalog
        assertEquals(themes.size,themes.map { it.id }.distinct().size)
        assertEquals(18,themes.count { it.group=="Colors" })
        for(group in listOf("Light gradient","Dark gradient")) {
            assertEquals(if (group == "Dark gradient") 28 else 25,themes.count { it.group==group })
            for(theme in themes.filter { it.group==group }) {
                val colors=theme.gradient!!;val stops=theme.positions!!
                assertEquals(colors.size,stops.size)
                assertEquals(0f,stops.first(),0f);assertEquals(1f,stops.last(),0f)
                assertTrue(stops.asList().zipWithNext().all { (a,b) -> b>a })
                assertTrue(colors.all { it ushr 24==255 })
                assertEquals(0x40ffffff,theme.palette.keys)
                theme.mesh?.let { assertEquals(17 * 17, it.size); assertTrue(it.all { color -> color ushr 24 == 255 }) }
            }
        }
    }
    /** A mesh is a smooth background: a cell far from its neighbours is a sampled key label, which shows as a speck. */
    @Test fun meshBackgroundsHaveNoIsolatedSpecks() {
        val meshes=ObadhColors.catalog.mapNotNull { theme -> theme.mesh?.let { theme.id to it } }
        assertEquals(5,meshes.size)
        fun luma(c:Int)=(2126*(c shr 16 and 255)+7152*(c shr 8 and 255)+722*(c and 255))/10000.0
        for((id,mesh) in meshes) for(y in 0 until 17) for(x in 0 until 17) {
            val neighbours=(-1..1).flatMap { dy -> (-1..1).map { dx -> dy to dx } }.filter { it!=0 to 0 }
                .map { (dy,dx) -> y+dy to x+dx }.filter { (j,i) -> j in 0 until 17 && i in 0 until 17 }
                .map { (j,i) -> luma(mesh[j*17+i]) }.sorted()
            val median=if(neighbours.size%2==1) neighbours[neighbours.size/2] else (neighbours[neighbours.size/2-1]+neighbours[neighbours.size/2])/2
            assertTrue("$id cell ($y,$x) stands out from its neighbours", kotlin.math.abs(luma(mesh[y*17+x])-median)<=20.0)
        }
    }
    @Test fun photoOverlaysMatchMeasuredOpacityAndLegacyColorsRemainValid() {
        val photo=ObadhColors.palette("photo",false)
        assertEquals(0x4dffffff,photo.keys);assertEquals(0x0dffffff,photo.functional)
        assertEquals(0xff5e97f6.toInt(),photo.accent)
        assertEquals(ObadhColors.palette("pink",false),ObadhColors.palette("rose",true))
    }
}
