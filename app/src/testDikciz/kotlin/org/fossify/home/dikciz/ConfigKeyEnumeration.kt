package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.junit.Assert.assertTrue

/**
 * Every configuration leaf, derived from the data classes so that a new
 * field shows up by itself. Shared by the settings row coverage test and
 * the settings/MCP parity test.
 */
internal object ConfigKeyEnumeration {

    fun fieldNames(clazz: Class<*>): List<String> {
        val ctorCount = clazz.declaredConstructors
            .filterNot { it.isSynthetic }
            .maxOfOrNull { it.parameterCount }
            ?: error("No constructor found on ${clazz.name}")
        // Kotlin data classes emit component1()..componentN() matching the
        // primary constructor parameters in order; declaredFields match in
        // declaration order before static/companion fields.
        val instanceFields = clazz.declaredFields
            .filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .filterNot { it.isSynthetic }
            .filterNot { it.name.endsWith("\$delegate") }
            .map { it.name }
            .take(ctorCount)
        assertTrue(
            "Expected $ctorCount constructor fields on ${clazz.simpleName}, got $instanceFields",
            instanceFields.size == ctorCount,
        )
        return instanceFields
    }

    fun allKeys(): Set<String> {
        val keys = linkedSetOf<String>()
        val nested = mapOf<String, Class<*>>(
            "limits" to DikcizLimits::class.java,
            "logging" to DikcizLoggingConfiguration::class.java,
            "nativeGrid" to DikcizNativeGrid::class.java,
            "chrome" to DikcizChromeConfiguration::class.java,
            "frecency" to DikcizFrecencyConfiguration::class.java,
            "searchProviders" to DikcizSearchProvidersConfiguration::class.java,
            "profiles" to DikcizProfilesConfiguration::class.java,
            "categories" to DikcizCategoriesConfiguration::class.java,
            "appearance" to DikcizAppearanceConfiguration::class.java,
            "drawer" to DikcizDrawerConfiguration::class.java,
            "categoryOrganization" to DikcizCategoryOrganization::class.java,
            "drawerOrganization" to DikcizDrawerOrganization::class.java,
            "drawerNavigation" to DikcizDrawerNavigation::class.java,
            "knownApps" to DikcizKnownAppsSettings::class.java,
            "embeddingStudent" to
                DikcizEmbeddingStudentSettings::class.java,
        )
        fieldNames(HomeConfiguration::class.java).forEach { field ->
            when {
                field == "gestures" -> {
                    DikcizGesture.entries.forEach { gesture ->
                        keys += "gestures.${gesture.persistedValue}"
                    }
                }
                field in nested -> {
                    fieldNames(nested.getValue(field)).forEach { child ->
                        keys += "$field.$child"
                    }
                }
                else -> keys += field
            }
        }
        return keys
    }
}
