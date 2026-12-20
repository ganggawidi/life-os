package com.personal.lifeos.vault

import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidTargetTest {
    @Test fun autofillRequiresBothExactPackageAndCurrentCertificate() {
        val target = AndroidTarget("com.example.login", "a".repeat(64))
        val match = Login("Match", "sample", "sample", target)
        val candidates = listOf(
            match,
            match.copy(androidTarget = target.copy(packageName = "com.example.login.fake")),
            match.copy(androidTarget = target.copy(signingSha256 = "b".repeat(64))),
            match.copy(androidTarget = null)
        )
        assertEquals(listOf(match), loginsForTarget(candidates, target))
    }
}
