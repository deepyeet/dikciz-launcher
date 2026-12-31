package org.fossify.home.dikciz

import java.io.File

/** The classifier assets that ship, parsed once for JVM tests. */
internal object DikcizShippedCategoryModel {
    val model: DikcizCategoryModel by lazy {
        DikcizCategoryModelAssets.parse(
            asset(DikcizCategoryModelAssets.POPULAR_ASSET),
            asset(DikcizCategoryModelAssets.MODEL_ASSET),
            asset(DikcizCategoryModelAssets.KNOWN_ASSET),
        )
    }

    fun evidence(
        installed: List<DikcizLaunchableApp> = emptyList(),
        blockedPackages: Set<String> = emptySet(),
    ) = DikcizCategoryEvidenceSource(
        classifier = DikcizCategoryClassifierV2(model),
        installed = installed,
        blockedPackages = blockedPackages,
    )

    private fun asset(name: String): String = listOf(
        File("src/dikciz/assets/$name"),
        File("app/src/dikciz/assets/$name"),
    ).first { it.isFile }.readText()
}
