package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D29-2 classifier guards. Two rules, both mandatory:
 *
 * 1. Text must agree. Permissions (and the icon) may
 *    strengthen a model hit but never choose its bucket:
 *    a hit only clears when the text-only winner (package,
 *    label, character and description features plus bias)
 *    is in the same bucket as the overall winner. Before
 *    this, the label "PGP" plus NFC, CAMERA and
 *    USE_BIOMETRIC permissions cleared the margin as
 *    payments_wallet.
 * 2. An encryption name vetoes Finance. Every route into
 *    Finance for such an app is accounted for below; only
 *    the audited popular-app table may still say Finance.
 */
class DikcizCategoryClassifierGuardTest {

    private val model = DikcizShippedCategoryModel.model
    private val classifier = DikcizCategoryClassifierV2(model)

    private fun bucket(domain: DikcizAppDomain?): String? =
        domain?.let {
            DikcizTaxonomy.project(it, DikcizTaxonomyAxis.Purpose)
        }

    private fun pgpApps(): List<Pair<String, String>> {
        val name =
            "src/testDikcizDebug/resources/" +
                "category-pgp-regression-v1.json"
        val text = listOf(File(name), File("app/$name"))
            .first { it.isFile }.readText()
        val apps = JSONObject(text).getJSONArray("apps")
        return (0 until apps.length()).map { index ->
            val app = apps.getJSONObject(index)
            app.getString("label") to app.getString("packageName")
        }
    }

    @Test
    fun encryptionNamesNeverLandInFinance() {
        val permissionSets = listOf(
            emptySet(),
            setOf("NFC"),
            setOf("CAMERA"),
            setOf("USE_BIOMETRIC"),
            setOf("NFC", "CAMERA", "USE_BIOMETRIC"),
        )
        val capabilities = listOf(
            emptySet(),
            setOf(DikcizAppCapability.NFC_HCE),
        )
        val descriptions = listOf<String?>(
            null,
            "crypto wallet for coins and tokens",
        )
        for ((label, packageName) in pgpApps()) {
            for (permissions in permissionSets) {
                for (caps in capabilities) {
                    for (description in descriptions) {
                        val verdict = classifier.appVerdict(
                            DikcizAppClassifierSignals(
                                packageName = packageName,
                                label = label,
                                manifestFlags = DikcizManifestFlags(
                                    capabilities = caps,
                                    permissionBits = permissions,
                                ),
                                descriptionText = description,
                            ),
                        )
                        val where =
                            "$label $permissions $caps $description"
                        assertFalse(
                            "$where -> $verdict",
                            bucket(verdict.domain) == "Finance",
                        )
                        assertTrue(
                            "$where -> $verdict",
                            verdict.domain == null ||
                                bucket(verdict.domain) ==
                                "Security & Privacy",
                        )
                        // Only the audited popular table may
                        // auto-assign an encryption name, and
                        // only to Security (OpenKeychain,
                        // D29-15); the lexicon route itself
                        // stays suggest-only.
                        assertTrue(
                            "$where auto-assigns: $verdict",
                            !verdict.tier.autoAssignEligible ||
                                (verdict.tier ==
                                    DikcizCategoryTierV2
                                        .EXACT_POPULAR_APP &&
                                    bucket(verdict.domain) ==
                                    "Security & Privacy"),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun encryptionNameSuggestsSecurityWithHonestReason() {
        val verdict = classifier.appVerdict(
            DikcizAppClassifierSignals(
                packageName = "org.example.pgp",
                label = "PGP",
                manifestFlags = DikcizManifestFlags(
                    capabilities = setOf(DikcizAppCapability.NFC_HCE),
                    permissionBits =
                        setOf("NFC", "CAMERA", "USE_BIOMETRIC"),
                ),
            ),
        )
        assertEquals(
            DikcizCategoryTierV2.MODEL_FEATURE_HIT, verdict.tier,
        )
        assertEquals(DikcizAppDomain.PasswordAuth, verdict.domain)
        assertEquals(
            listOf("Name says encryption · Security & Privacy"),
            verdict.reasons,
        )
    }

    @Test
    fun permissionsCannotChooseTheBucket() {
        // The text says nothing financial; the permissions
        // alone used to pick payments_wallet and clear.
        val prediction = classifier.predict(
            DikcizAppClassifierSignals(
                packageName = "org.example.pgp",
                label = "PGP",
                manifestFlags = DikcizManifestFlags(
                    permissionBits =
                        setOf("NFC", "CAMERA", "USE_BIOMETRIC"),
                ),
            ),
        )
        assertTrue(
            "permissions chose the bucket: $prediction",
            prediction == null || !prediction.clearsMargin ||
                bucket(prediction.domain) != "Finance",
        )
    }

    @Test
    fun everyFinanceRouteIsAccountedFor() {
        val pgp = DikcizAppClassifierSignals(
            packageName = "org.example.pgp",
            label = "PGP",
        )
        // Explicit manifest role: no role maps to Finance,
        // and an explicit role beats the encryption rule.
        val vpn = classifier.appVerdict(
            pgp.copy(
                manifestFlags = DikcizManifestFlags(
                    capabilities = setOf(DikcizAppCapability.VPN),
                ),
            ),
        )
        assertEquals(
            DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE, vpn.tier,
        )
        assertEquals(DikcizAppDomain.VpnAdblock, vpn.domain)
        // Android category: none maps to Finance either.
        for ((category, domain) in model.androidCategories) {
            assertFalse(
                "android category $category -> $domain",
                bucket(domain) == "Finance",
            )
            val verdict = classifier.appVerdict(
                pgp.copy(androidCategory = category),
            )
            assertFalse(
                "category $category -> $verdict",
                bucket(verdict.domain) == "Finance",
            )
        }
        // Every capability: only the soft NFC_HCE domain
        // points at Finance, and the veto stops it (see
        // the fixture test). A new Finance route fails here.
        for (capability in DikcizAppCapability.entries) {
            capability.modelRole?.let { role ->
                assertFalse(
                    "$capability role $role",
                    bucket(model.manifestRoles[role]) == "Finance",
                )
            }
            if (capability != DikcizAppCapability.NFC_HCE) {
                assertFalse(
                    "$capability soft ${capability.softDomain}",
                    bucket(capability.softDomain) == "Finance",
                )
            }
        }
        assertEquals(
            DikcizAppDomain.PaymentsWallet,
            DikcizAppCapability.NFC_HCE.softDomain,
        )
        // Developer link and graph link: the encryption
        // verdict answers first, so neither is reached.
        val bankPeer = DikcizCategoryVerdict(
            tier = DikcizCategoryTierV2.EXACT_POPULAR_APP,
            domain = DikcizAppDomain.Banking,
        )
        val developerContext = DikcizClassificationContext(
            peers = mapOf(
                "org.example.bank/org.example.bank.Main" to bankPeer,
            ),
            megaVendors = model.megaVendors,
        )
        val developer = classifier.classify(
            "org.example.pgp/org.example.pgp.Main",
            pgp,
            DikcizTaxonomyAxis.Purpose,
            developerContext,
        )
        assertEquals(DikcizAppDomain.PasswordAuth, developer.domain)
        val graphContext = DikcizClassificationContext(
            peers = mapOf(
                "org.acme.bank/org.acme.bank.Main" to bankPeer,
                "org.brio.bank/org.brio.bank.Main" to bankPeer,
            ),
            graphNeighbors = mapOf(
                "org.example.pgp/org.example.pgp.Main" to listOf(
                    "org.acme.bank/org.acme.bank.Main" to 1.0,
                    "org.brio.bank/org.brio.bank.Main" to 1.0,
                ),
            ),
            megaVendors = model.megaVendors,
        )
        val graph = classifier.classify(
            "org.example.pgp/org.example.pgp.Main",
            pgp,
            DikcizTaxonomyAxis.Purpose,
            graphContext,
        )
        assertEquals(DikcizAppDomain.PasswordAuth, graph.domain)
        // Member centroid: with no taxonomy axis the
        // app-only verdict is skipped, so a Finance-titled
        // existing category must not claim the app either.
        val finance = DikcizAppCategory(
            id = "finance", title = "Finance",
        )
        val centroids = DikcizMemberCentroid.prepare(
            listOf(
                finance to listOf(
                    DikcizAppClassifierSignals(
                        "org.example.pgp", "PGP",
                    ),
                    DikcizAppClassifierSignals(
                        "org.example.pgptool", "PGPTool",
                    ),
                ),
            ),
        )
        val centroidContext = DikcizClassificationContext(
            centroids = centroids,
        )
        val noAxis = classifier.classify(
            "org.example.pgp/org.example.pgp.Main",
            pgp,
            DikcizTaxonomyAxis.None,
            centroidContext,
        )
        assertEquals(DikcizCategoryTierV2.NONE, noAxis.tier)
        val withAxis = classifier.classify(
            "org.example.pgp/org.example.pgp.Main",
            pgp,
            DikcizTaxonomyAxis.Purpose,
            centroidContext,
        )
        assertEquals(DikcizAppDomain.PasswordAuth, withAxis.domain)
        // The one route that may still say Finance: the
        // audited popular-app table, by package name.
        val audited = DikcizCategoryClassifierV2(
            DikcizCategoryModel(
                popular = mapOf(
                    "org.example.pgp" to DikcizAppDomain.Banking,
                ),
                bias = model.bias,
                features = model.features,
                marginThreshold = model.marginThreshold,
                manifestRoles = model.manifestRoles,
                androidCategories = model.androidCategories,
                iconWeights = model.iconWeights,
                iconCap = model.iconCap,
                megaVendors = model.megaVendors,
            ),
        )
        val popular = audited.appVerdict(pgp)
        assertEquals(
            DikcizCategoryTierV2.EXACT_POPULAR_APP, popular.tier,
        )
        assertEquals(DikcizAppDomain.Banking, popular.domain)
    }

    @Test
    fun realFinanceNamesStayFinance() {
        // OTP is a bank in Hungary; the lexicon excludes
        // the ambiguous token on purpose.
        val otp = classifier.appVerdict(
            DikcizAppClassifierSignals(
                packageName = "hu.otpbank.mobile",
                label = "OTP Bank",
                manifestFlags = DikcizManifestFlags(
                    capabilities = setOf(DikcizAppCapability.NFC_HCE),
                    permissionBits = setOf("NFC"),
                ),
            ),
        )
        assertEquals("Finance", bucket(otp.domain))
        // A banking app with NFC: text and manifest agree.
        val bank = classifier.appVerdict(
            DikcizAppClassifierSignals(
                packageName = "com.example.bank",
                label = "Example Bank",
                manifestFlags = DikcizManifestFlags(
                    capabilities = setOf(DikcizAppCapability.NFC_HCE),
                    permissionBits =
                        setOf("NFC"),
                ),
            ),
        )
        assertEquals("Finance", bucket(bank.domain))
        // A crypto wallet is Finance: crypto/wallet are
        // deliberately not encryption vocabulary.
        val wallet = classifier.appVerdict(
            DikcizAppClassifierSignals(
                packageName = "com.example.cryptowallet",
                label = "Crypto Wallet",
                manifestFlags = DikcizManifestFlags(
                    capabilities = setOf(DikcizAppCapability.NFC_HCE),
                    permissionBits = setOf(
                        "NFC", "CAMERA", "USE_BIOMETRIC",
                    ),
                ),
            ),
        )
        assertEquals("Finance", bucket(wallet.domain))
    }

    @Test
    fun lexiconSeesGluedEncryptionNames() {
        // Camel-glued labels hide the vocabulary across a
        // boundary; the label alone must still match.
        for (label in listOf(
            "EasyPGP", "MyKeePass", "BankAuthenticator",
        )) {
            assertTrue(
                label,
                DikcizClassifierLexicon.matchesEncryption(
                    label, "org.example.tool",
                ),
            )
        }
        assertFalse(
            DikcizClassifierLexicon.matchesEncryption(
                "OTP Bank", "hu.otpbank.mobile",
            ),
        )
    }

    @Test
    fun hierarchicalPoolingBeatsSiblingCancellation() {
        // CL-8: Finance sibling leaves split the flat
        // margin (banking 3.0 vs payments 2.9 = 0.1 gap),
        // so the legacy flat gate abstains at margin 1.0;
        // bucket pooling sees Finance as a whole.
        fun financeModel(temperature: Double?) = DikcizCategoryModel(
            popular = emptyMap(),
            bias = DoubleArray(DikcizAppDomain.entries.size),
            features = mapOf(
                "pkg:bank" to DikcizFeatureWeights(
                    intArrayOf(
                        DikcizAppDomain.Banking.ordinal,
                        DikcizAppDomain.PaymentsWallet.ordinal,
                        DikcizAppDomain.InvestingCrypto.ordinal,
                        DikcizAppDomain.Messaging.ordinal,
                    ),
                    doubleArrayOf(3.0, 2.9, 2.8, 2.5),
                ),
            ),
            marginThreshold = 1.0,
            manifestRoles = emptyMap(),
            androidCategories = emptyMap(),
            iconWeights = emptyMap(),
            iconCap = 0.0,
            megaVendors = emptySet(),
            bucketTemperature = temperature,
            minBucketProb = 0.4,
        )
        val signals = DikcizAppClassifierSignals(
            packageName = "com.example.bank",
            label = "Example",
        )
        val flat = DikcizCategoryClassifierV2(financeModel(null))
            .predict(signals)
        assertFalse(flat!!.clearsMargin)
        val pooled = DikcizCategoryClassifierV2(financeModel(1.0))
            .predict(signals)
        assertTrue(pooled!!.clearsMargin)
        assertEquals(DikcizAppDomain.Banking, pooled.domain)
        assertTrue(pooled.margin > 1.0)
        assertTrue(pooled.topBucketProb!! > 0.5)
    }

    @Test
    fun hierarchicalLogitParityWithPython() {
        // CL-8: 200 Dev-CV apps, shipped weights, tau=1.0;
        // winner/delta/top-bucket prob within 1e-9 of the
        // Python hierarchical_scores fixture.
        val name = "src/testDikcizDebug/resources/" +
            "hierarchical-parity-v1.json"
        val fixture = JSONObject(
            listOf(File(name), File("app/$name"))
                .first { it.isFile }.readText(),
        )
        val hierarchical = DikcizCategoryModel(
            popular = emptyMap(),
            bias = model.bias,
            features = model.features,
            marginThreshold = fixture.getDouble("margin"),
            manifestRoles = model.manifestRoles,
            androidCategories = model.androidCategories,
            iconWeights = emptyMap(),
            iconCap = 0.0,
            megaVendors = model.megaVendors,
            bucketTemperature = fixture.getDouble("tau"),
            minBucketProb = 0.0,
        )
        val pooledClassifier = DikcizCategoryClassifierV2(hierarchical)
        val cases = fixture.getJSONArray("cases")
        assertEquals(200, cases.length())
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val permissions = case.getJSONArray("permissions")
            val prediction = pooledClassifier.predict(
                DikcizAppClassifierSignals(
                    packageName = case.getString("packageName"),
                    label = case.getString("name"),
                    manifestFlags = DikcizManifestFlags(
                        permissionBits = (0 until permissions.length())
                            .map { permissions.getString(it) }
                            .toSet(),
                    ),
                ),
            )
            if (!case.getBoolean("textMatched")) {
                assertEquals(null, prediction)
                continue
            }
            assertEquals(
                case.getString("packageName"),
                case.getString("winner"),
                prediction!!.domain.persistedValue,
            )
            assertEquals(
                case.getDouble("delta"), prediction.margin, 1e-9,
            )
            assertEquals(
                case.getDouble("topBucketProb"),
                prediction.topBucketProb!!, 1e-9,
            )
        }
    }
}
