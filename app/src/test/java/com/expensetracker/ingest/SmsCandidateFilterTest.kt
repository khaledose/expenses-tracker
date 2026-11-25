package com.expensetracker.ingest

import com.expensetracker.domain.parse.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsCandidateFilterTest {

    @Test
    fun allLockedFixturesAreCandidates() {
        Fixtures.allIds.forEach { id ->
            val candidate = SmsCandidateFilter.classify(Fixtures.body(id))
            assertEquals("fixture $id must survive the prefilter", SmsCandidate.Transaction, candidate)
        }
    }

    @Test
    fun englishOtpIsRejectedEvenWhenItMentionsMoney() {
        assertEquals(
            SmsRejectionReason.OTP,
            SmsCandidateFilter.rejection(
                "Your CIB verification code is 4821 for EGP 200.00. Do not share it.",
            ),
        )
        assertEquals(
            SmsRejectionReason.OTP,
            SmsCandidateFilter.rejection("OTP 918233. Never share this one-time password."),
        )
    }

    @Test
    fun arabicOtpAndSharingWarningsAreRejected() {
        assertEquals(
            SmsRejectionReason.OTP,
            SmsCandidateFilter.rejection("رمز التحقق 4821. لا تشارك هذا الرمز مع أي شخص."),
        )
        assertEquals(
            SmsRejectionReason.OTP,
            SmsCandidateFilter.rejection("كود الدخول الخاص بك هو 7712، لا تشاركه."),
        )
    }

    @Test
    fun obviousMarketingWithoutATransactionIsRejected() {
        assertEquals(
            SmsRejectionReason.MARKETING,
            SmsCandidateFilter.rejection(
                "Exclusive offer from CIB: 20% discount on all purchases. Apply now!",
            ),
        )
        assertEquals(
            SmsRejectionReason.MARKETING,
            SmsCandidateFilter.rejection("عرض خاص: خصم 20% على كل المشتريات. اشترك الآن"),
        )
    }

    @Test
    fun marketingThatIsReallyATransactionIsKept() {
        assertTrue(
            SmsCandidateFilter.isCandidate(
                "Cashback offer: EGP 10.00 was credited to your card ending 4017.",
            ),
        )
    }

    @Test
    fun messagesWithoutMoneyOrATransactionVerbAreRejected() {
        assertEquals(
            SmsRejectionReason.NOT_TRANSACTION,
            SmsCandidateFilter.rejection("Dear customer, your monthly statement is ready."),
        )
        assertEquals(
            SmsRejectionReason.NOT_TRANSACTION,
            SmsCandidateFilter.rejection("Your credit card application was received."),
        )
        assertEquals(
            SmsRejectionReason.NOT_TRANSACTION,
            SmsCandidateFilter.rejection("   "),
        )
    }

    @Test
    fun aTransactionVerbWithoutAnAmountIsStillACandidate() {
        assertTrue(SmsCandidateFilter.isCandidate("Your card was charged at Carrefour."))
        assertTrue(SmsCandidateFilter.isCandidate("تم تنفيذ تحويل لحظي من حسابك"))
        assertNull(SmsCandidateFilter.rejection("Card purchased online"))
    }

    @Test
    fun currencyOrAmountAloneIsACandidate() {
        assertTrue(SmsCandidateFilter.isCandidate("Amount: 87.21"))
    }

    @Test
    fun balanceOnlyAlertsAreRejectedButTransactionsMentioningBalancePass() {
        assertEquals(
            SmsRejectionReason.BALANCE_ONLY,
            SmsCandidateFilter.rejection("Available balance EGP 1,204.50"),
        )
        assertTrue(
            SmsCandidateFilter.isCandidate(
                "Your card was charged EGP 10.00. Available balance is EGP 1,204.50",
            ),
        )
    }

    @Test
    fun filterIsDeterministicAndDoesNotMutateTheBody() {
        val body = Fixtures.body(Fixtures.CIB_INSTAPAY)
        val before = body.toByteArray(Charsets.UTF_8).contentHashCode()
        SmsCandidateFilter.classify(body)
        assertEquals(before, body.toByteArray(Charsets.UTF_8).contentHashCode())
        assertFalse(SmsCandidateFilter.isCandidate(""))
    }
}
