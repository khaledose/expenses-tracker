package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.ProfileSenderOverrideEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SenderRouteResolverTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var resolver: SenderRouteResolver

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        resolver = SenderRouteResolver(
            bankDao = database.bankDao(),
            profileDao = database.profileDao(),
            profileGroupDao = database.profileGroupDao(),
            overrideDao = database.profileSenderOverrideDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun globalSenderResolvesThroughBankToItsGroup() = runBlocking {
        val route = resolver.resolve("  cib ")

        assertEquals(SenderRouteSource.GROUP_SENDER, route.source)
        assertEquals("CIB", route.normalizedSender)
        assertEquals("CIB", route.bank?.id)
        assertEquals(SeedData.bankProfileGroupId("CIB"), route.group?.id)
        assertEquals(ProfileGroupType.BANK, route.group?.type)
        assertNull(route.forcedProfile)
        assertTrue(route.isKnown)
    }

    @Test
    fun walletOverrideWinsOverTheGlobalSender() = runBlocking {
        val groupId = SeedData.bankProfileGroupId("CIB")
        database.profileDao().insert(
            ProfileEntity(
                id = "wallet-override",
                groupId = groupId,
                type = ProfileType.WALLET,
                name = "Vodafone wallet",
                bankId = "CIB",
                last4 = null,
                billingStartDay = null,
                billingCycleDays = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
        database.profileSenderOverrideDao().insert(
            ProfileSenderOverrideEntity(
                profileId = "wallet-override",
                sender = "Vodafone",
                normalizedSender = SeedData.normalizeSender("Vodafone"),
            ),
        )

        val route = resolver.resolve("vodafone")

        assertEquals(SenderRouteSource.WALLET_OVERRIDE, route.source)
        assertEquals("VODAFONE", route.normalizedSender)
        assertEquals("wallet-override", route.forcedProfile?.id)
        assertEquals(groupId, route.group?.id)
        assertEquals("CIB", route.bank?.id)
    }

    @Test
    fun staleOverrideFallsThroughToTheGlobalBinding() = runBlocking {
        database.profileDao().insert(
            ProfileEntity(
                id = "wallet-deleted",
                groupId = SeedData.bankProfileGroupId("CIB"),
                type = ProfileType.WALLET,
                name = "Old wallet",
                bankId = "CIB",
                last4 = null,
                billingStartDay = null,
                billingCycleDays = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
                deletedAt = TEST_NOW,
            ),
        )
        database.profileSenderOverrideDao().insert(
            ProfileSenderOverrideEntity(
                profileId = "wallet-deleted",
                sender = "CIB",
                normalizedSender = "CIB",
            ),
        )

        val route = resolver.resolve("CIB")

        assertEquals(SenderRouteSource.GROUP_SENDER, route.source)
        assertEquals("CIB", route.bank?.id)
        assertNull(route.forcedProfile)
    }

    @Test
    fun unknownOrBlankSenderIsUnassigned() = runBlocking {
        val unknown = resolver.resolve("NOT A BANK")
        assertEquals(SenderRouteSource.UNKNOWN, unknown.source)
        assertEquals("NOT A BANK", unknown.normalizedSender)
        assertNull(unknown.bank)
        assertNull(unknown.group)
        assertNull(unknown.forcedProfile)
        assertTrue(!unknown.isKnown)

        val blank = resolver.resolve("   ")
        assertEquals(SenderRouteSource.UNKNOWN, blank.source)
        assertEquals("", blank.normalizedSender)
    }
}
