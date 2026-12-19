package runtime

import org.junit.Assert.*
import org.junit.Test

class LaunchOverridesTest {
    @Test fun changingOneDriverFieldKeepsInheritedFieldsLive() {
        val edited = LaunchOverrides.editGraphics("", "version=A;memory=1", "version=A;memory=2")
        assertEquals("memory=2", edited)
        assertEquals("version=B;memory=2", LaunchOverrides.graphics("version=B;memory=3", edited))
    }

    @Test fun explicitDriverDoesNotReuseAnotherBlacklist() {
        val base = "version=A;blacklistedExtensions=ext;memory=2"
        assertEquals("version=B;memory=2", LaunchOverrides.graphics(base, "version=B"))
        assertEquals(base, LaunchOverrides.graphics(base, "version=A"))
        assertEquals("version=B;memory=2;blacklistedExtensions=x",
            LaunchOverrides.graphics(base, "version=B;blacklistedExtensions=x"))
    }

    @Test fun clearingGpuIdentityDoesNotPinOtherFields() {
        val local = LaunchOverrides.editGraphics("memory=3", "spoofDeviceId=1;memory=3", "memory=3")
        assertEquals("memory=3;spoofDeviceId=", local)
    }

    @Test fun zeroAndMissingAreDifferent() {
        assertEquals("version=2,framerate=0", LaunchOverrides.merge("version=2,framerate=60", "framerate=0", ','))
        assertEquals("version=2,framerate=60", LaunchOverrides.merge("version=2,framerate=60", null, ','))
        assertEquals("a=1,b=0", LaunchOverrides.merge("a=1,b=1", "b=0", ','))
    }

    @Test fun environmentChangesAndDeletionsAreIndependent() {
        val changes = LaunchOverrides.environment(EnvVars("A=1 B=2 C=3"), EnvVars("A=1 B=0"))
        assertEquals("B=0", changes.values)
        assertEquals("A=9 B=0 D=4", changes.resolve(EnvVars("A=9 B=5 C=7 D=4")).toString())
    }

    @Test fun deletingOnlyOneVariableDoesNotClearOthers() {
        val changes = LaunchOverrides.environment(EnvVars("A=1 B=2"), EnvVars("B=2"))
        assertNull(changes.values)
        assertEquals("B=9", changes.resolve(EnvVars("A=2 B=9")).toString())
    }

    @Test fun explicitEmptyAndInheritedEnvironmentDiffer() {
        val parent = EnvVars("A=1")
        assertTrue(LaunchOverrides.environment(parent, EnvVars()).resolve(parent).isEmpty())
        assertEquals("A=1", LaunchOverrides.Environment(null, null).resolve(parent).toString())
    }

    @Test fun structuredValuesSurviveRoundTrip() {
        val edited = EnvVars().apply { put("PATH_TEST", "a b=c") }
        val changes = LaunchOverrides.environment(EnvVars(), edited)
        assertEquals("a b=c", changes.resolve(EnvVars())["PATH_TEST"])
    }
}
