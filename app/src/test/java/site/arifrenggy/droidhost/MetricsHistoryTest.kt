package site.arifrenggy.droidhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsHistoryTest {

    private fun sample(at: Long, rss: Double, cpu: Double) =
        MetricsHistory.Sample(at, rss, cpu, 0)

    @Test
    fun encodeDecodeRoundTrip() {
        val samples = listOf(sample(1_000, 42.5, 3.25), sample(31_000, 43.0, 4.0))
        assertEquals(samples, MetricsHistory.decode(MetricsHistory.encode(samples)))
        assertEquals(emptyList<MetricsHistory.Sample>(), MetricsHistory.decode(""))
        assertEquals(emptyList<MetricsHistory.Sample>(), MetricsHistory.decode("junk"))
    }

    @Test
    fun appendRespectsIntervalAndCap() {
        val first = MetricsHistory.appendCapped(emptyList(), sample(0, 10.0, 0.0))
        val tooSoon = MetricsHistory.appendCapped(first, sample(5_000, 11.0, 0.1))
        assertEquals(1, tooSoon.size)
        val later = MetricsHistory.appendCapped(first, sample(30_000, 11.0, 0.5))
        assertEquals(2, later.size)
        var many = emptyList<MetricsHistory.Sample>()
        repeat(300) { i ->
            many = MetricsHistory.appendCapped(many, sample(i * 30_000L, 10.0, i.toDouble()))
        }
        assertEquals(MetricsHistory.MAX_SAMPLES, many.size)
    }

    @Test
    fun cpuPercentFromCumulativeSeconds() {
        val samples = listOf(
            sample(0, 10.0, 100.0),
            sample(30_000, 10.0, 115.0), // 15 CPU-s in 30 wall-s = 50%
            sample(60_000, 10.0, 115.0), // idle = 0%
            sample(90_000, 10.0, 2.0),   // restart resets counter -> 0%
        )
        val percents = MetricsHistory.cpuPercents(samples)
        assertEquals(3, percents.size)
        assertEquals(50.0, percents[0], 0.001)
        assertEquals(0.0, percents[1], 0.001)
        assertEquals(0.0, percents[2], 0.001)
    }
}

class VariablesTest {

    @Test
    fun parseAndSerialize() {
        val vars = Variables.parse("A=1\n# comment\n\nB=x=y\nBADLINE\n C = spaced ")
        assertEquals(
            listOf(
                Variables.Var("A", "1"),
                Variables.Var("B", "x=y"),
                Variables.Var("C", " spaced "),
            ),
            vars,
        )
        assertEquals("A=1\nB=x=y", Variables.serialize(vars.take(2)))
    }

    @Test
    fun keyValidationAndMask() {
        assertTrue(Variables.isValidKey("DATABASE_URL"))
        assertTrue(Variables.isValidKey("_PRIVATE"))
        assertFalse(Variables.isValidKey("1BAD"))
        assertFalse(Variables.isValidKey("HAS-DASH"))
        assertEquals("••••••••", Variables.mask("secret-value"))
        assertEquals("(empty)", Variables.mask(""))
    }

    @Test
    fun stripSealedRemovesValuesOnly() {
        val stripped = Variables.stripSealed(
            "API_KEY=abc123\nMODE=prod",
            setOf("API_KEY"),
        )
        assertEquals("API_KEY=\nMODE=prod", stripped)
    }

    @Test
    fun referencesUseServiceFieldSyntax() {
        val refs = Variables.referencesFor("mydb")
        assertEquals("DATABASE_URL", refs[0].first)
        assertEquals("\${{mydb.DATABASE_URL}}", refs[0].second)
    }
}
