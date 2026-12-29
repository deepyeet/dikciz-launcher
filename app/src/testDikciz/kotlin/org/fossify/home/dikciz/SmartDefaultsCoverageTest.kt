package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D29-8 coverage: every Boolean of the frecency and
 * drawer configurations and every nullable field of
 * drawer organisation has a classified smart-defaults
 * row, so a future switch is classified on purpose.
 */
class SmartDefaultsCoverageTest {

    @Test
    fun coverageClassifiesEverySwitch() {
        val classified = DikcizSmartDefaults.classifiedIds
        val frecencyBooleans =
            DikcizFrecencyConfiguration::class.java
                .declaredFields
                .filter { it.type == Boolean::class.javaPrimitiveType }
                .map { "frecency." + it.name }
        val drawerBooleans =
            DikcizDrawerConfiguration::class.java
                .declaredFields
                .filter { it.type == Boolean::class.javaPrimitiveType }
                .map { "drawer." + it.name }
        val orgNullable =
            DikcizDrawerOrganization::class.java
                .declaredFields
                .filter {
                    !it.type.isPrimitive &&
                        it.name != "excludedMemberships" &&
                        it.name != "Companion" && !it.isSynthetic
                }
                .map { "drawerOrganization." + it.name }
        val navigationNullable =
            DikcizDrawerNavigation::class.java
                .declaredFields
                .filter {
                    !it.type.isPrimitive &&
                        it.name != "Companion" && !it.isSynthetic
                }
                .map { "drawerNavigation." + it.name }
        for (id in frecencyBooleans + drawerBooleans + orgNullable +
            navigationNullable) {
            assertTrue(
                "unclassified smart-defaults row: $id",
                id in classified,
            )
        }
    }
}
