package org.fossify.home.dikciz

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * D29-1 (V-9, V-19): dormant suspension follows token
 * lineage in every family, not only lifecycle. A token
 * minted after a gate epoch by a pre-epoch parent is the
 * same dormant holder; reaffirming the child, or every
 * pre-epoch ancestor, lifts it. Unreadable lineage and a
 * revoked ancestor fail closed.
 */
class DormantLineageTest {

    @Before
    fun installLineage() {
        DikcizDormancy.ancestryForTest = { tokenId ->
            when (tokenId) {
                CHILD -> listOf(PARENT to EPOCH - 1_000)
                GRANDCHILD -> listOf(
                    CHILD to EPOCH + 1_000,
                    PARENT to EPOCH - 1_000,
                )
                REVOKED_CHILD -> listOf(PARENT to 0L)
                UNREADABLE -> null
                else -> emptyList()
            }
        }
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(epoch = EPOCH),
        )
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = gate(),
                notification = gate(),
                shizuku = gate(),
            ),
        )
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                termux = bridge(),
                tasker = bridge(),
                muse = bridge(),
                share = bridge(),
            ),
        )
    }

    @After
    fun clearLineage() {
        DikcizDormancy.ancestryForTest = null
        DikcizLifecycle.resetForTest()
        DikcizPrivileged.resetForTest()
        DikcizBridges.resetForTest()
    }

    private fun gate(
        reaffirmed: Set<String> = emptySet(),
    ) = DikcizPrivileged.GateState(
        enabled = true, epoch = EPOCH,
        reaffirmedHolders = reaffirmed,
    )

    private fun bridge(
        reaffirmed: Set<String> = emptySet(),
    ) = DikcizBridges.BridgeState(
        enabled = true, epoch = EPOCH,
        reaffirmedHolders = reaffirmed,
    )

    private fun actor(id: String, createdAt: Long) =
        DikcizActor.token(
            DikcizRemoteAccess(
                id, "scoped", setOf("command.shell"),
                createdAt = createdAt,
            ) { true },
        )

    private val child get() = actor(CHILD, EPOCH + 1_000)
    private val grandchild get() = actor(GRANDCHILD, EPOCH + 2_000)
    private val ownerMinted get() = actor(OWNER_MINTED, EPOCH + 1_000)

    /** Every gate that must refuse a suspended holder. */
    private fun gates(): List<Pair<String, (DikcizActor) -> Unit>> =
        listOf(
            "lifecycle" to { DikcizLifecycle.requireNotDormant(it) },
            "accessibility" to {
                DikcizPrivileged.requireAccessibility(it)
            },
            "notification" to {
                DikcizPrivileged.requireNotification(it)
            },
            "shizuku" to { DikcizPrivileged.requireShizuku(it) },
            "termux" to {
                DikcizBridges.requireBridge(
                    it, DikcizBridges.BRIDGE_TERMUX,
                )
            },
            "tasker" to {
                DikcizBridges.requireBridge(
                    it, DikcizBridges.BRIDGE_TASKER,
                )
            },
            "muse" to {
                DikcizBridges.requireBridge(
                    it, DikcizBridges.BRIDGE_MUSE,
                )
            },
            "share" to {
                DikcizBridges.requireBridge(
                    it, DikcizBridges.BRIDGE_SHARE,
                )
            },
        )

    private fun assertSuspended(
        actor: DikcizActor,
        label: String,
    ) {
        for ((name, gate) in gates()) {
            try {
                gate(actor)
                fail("$name must refuse $label")
            } catch (expected: DikcizAutomationRequestException) {
                assertTrue(
                    "$name code ${expected.code}",
                    expected.code.endsWith("_suspended"),
                )
            }
        }
    }

    private fun assertPasses(actor: DikcizActor) {
        for ((name, gate) in gates()) {
            try {
                gate(actor)
            } catch (failure: DikcizAutomationRequestException) {
                fail("$name must pass: ${failure.code}")
            }
        }
    }

    @Test
    fun postEpochChildOfPreEpochParentIsRefusedEverywhere() {
        assertSuspended(child, "post-epoch child")
        assertSuspended(grandchild, "grandchild")
        // Wrapping in a job changes nothing.
        assertSuspended(
            DikcizActor.job("job-1", child), "job-wrapped child",
        )
    }

    @Test
    fun ownerMintedPostEpochTokenPassesEverywhere() {
        assertPasses(ownerMinted)
        assertPasses(DikcizActor.ownerUi("dock"))
    }

    @Test
    fun reaffirmingChildOrEveryPreEpochAncestorLifts() {
        val childReaffirmed = setOf("token:$CHILD")
        val parentReaffirmed = setOf("token:$PARENT")
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(
                epoch = EPOCH,
                reaffirmedHolders = childReaffirmed,
            ),
        )
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = gate(childReaffirmed),
                notification = gate(childReaffirmed),
                shizuku = gate(childReaffirmed),
            ),
        )
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                termux = bridge(childReaffirmed),
                tasker = bridge(childReaffirmed),
                muse = bridge(childReaffirmed),
                share = bridge(childReaffirmed),
            ),
        )
        assertPasses(child)

        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(
                epoch = EPOCH,
                reaffirmedHolders = parentReaffirmed,
            ),
        )
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = gate(parentReaffirmed),
                notification = gate(parentReaffirmed),
                shizuku = gate(parentReaffirmed),
            ),
        )
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                termux = bridge(parentReaffirmed),
                tasker = bridge(parentReaffirmed),
                muse = bridge(parentReaffirmed),
                share = bridge(parentReaffirmed),
            ),
        )
        assertPasses(child)
        assertPasses(grandchild)
    }

    @Test
    fun revokedParentAndUnreadableLineageFailClosed() {
        assertSuspended(
            actor(REVOKED_CHILD, EPOCH + 1_000),
            "child of revoked parent",
        )
        assertSuspended(
            actor(UNREADABLE, EPOCH + 1_000),
            "unreadable lineage",
        )
    }

    @Test
    fun holderListShowsSuspendedChild() {
        val holders = listOf(
            DikcizDormancy.HolderRef(
                CHILD, EPOCH + 1_000,
                ancestors = listOf(PARENT to EPOCH - 1_000),
            ),
            DikcizDormancy.HolderRef(
                OWNER_MINTED, EPOCH + 1_000,
            ),
        )
        assertEquals(
            listOf("token:$CHILD"),
            DikcizDormancy.suspendedHolderIds(
                holders, EPOCH, emptySet(),
            ),
        )
        assertEquals(
            emptyList<String>(),
            DikcizDormancy.suspendedHolderIds(
                holders, EPOCH, setOf("token:$CHILD"),
            ),
        )
    }

    @Test
    fun dockEpochSuspendsEveryScopedHolderUntilRepaired() {
        assertTrue(DikcizDormancy.isDockEpoch(1))
        assertFalse(DikcizDormancy.isDockEpoch(0))
        assertFalse(DikcizDormancy.isDockEpoch(EPOCH))
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 1,
                ),
                notification = DikcizPrivileged.GateState(
                    enabled = true, epoch = 2,
                    reaffirmedHolders = setOf("token:$CHILD"),
                ),
            ),
        )
        // Even an owner-minted post-2020 token suspends:
        // the stored epoch proves nothing about when the
        // gate was really turned on.
        try {
            DikcizPrivileged.requireAccessibility(ownerMinted)
            fail("dock epoch must suspend scoped holders")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                DikcizPrivileged.ERROR_SUSPENDED, expected.code,
            )
        }
        // A reaffirmed holder still passes.
        DikcizPrivileged.requireNotification(child)

        DikcizPrivileged.repairDockEpochs(EPOCH)
        val repaired = DikcizPrivileged.state()
        assertEquals(EPOCH, repaired.accessibility.epoch)
        assertEquals(EPOCH, repaired.notification.epoch)
        assertEquals(
            setOf("token:$CHILD"),
            repaired.notification.reaffirmedHolders,
        )
        // Repaired once: a later repair changes nothing.
        DikcizPrivileged.repairDockEpochs(EPOCH + 60_000)
        assertEquals(
            EPOCH, DikcizPrivileged.state().accessibility.epoch,
        )
        // After repair the owner-minted token passes and
        // the pre-epoch lineage still suspends.
        DikcizPrivileged.requireAccessibility(ownerMinted)
        try {
            DikcizPrivileged.requireAccessibility(child)
            fail("child of pre-epoch parent stays suspended")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                DikcizPrivileged.ERROR_SUSPENDED, expected.code,
            )
        }
    }

    private companion object {
        const val EPOCH = 1_700_000_000_000L
        const val PARENT = "parentparentpar1"
        const val CHILD = "childchildchild1"
        const val GRANDCHILD = "grandchildgrand1"
        const val OWNER_MINTED = "ownermintedown01"
        const val REVOKED_CHILD = "revokedchildrev1"
        const val UNREADABLE = "unreadableunread"
    }
}
