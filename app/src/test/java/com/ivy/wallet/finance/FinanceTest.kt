package com.ivy.wallet.finance

import java.time.LocalDate
import java.util.UUID
import javax.crypto.AEADBadTagException
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class FinanceTest {
    private val bill = Bill("Lunch", "wallet", "EGP", people = listOf(ME, "Aya", "Ali"),
        items = listOf(Line("Lunch", 90000)), paid = listOf(Movement(ME, SHOP, 90000)))

    @Test fun partialAndCompleteSettlement() {
        val unpaid = bill.settle()
        assertEquals(2, unpaid.size)
        assertTrue(unpaid.all { it.amount == 30000L && it.to == ME })
        val partial = bill.copy(paid = bill.paid + Movement("Aya", ME, 10000))
        assertEquals(20000L, partial.settle().first { it.from == "Aya" }.amount)
        assertEquals(emptyList<Movement>(), bill.copy(paid = bill.paid + unpaid).settle())
        assertEquals(30000L, bill.shares()[ME])
    }

    @Test fun thirdPartiesOnlyAndChange() {
        val third = bill.copy(paid = listOf(Movement(ME, SHOP, 30000), Movement("Aya", SHOP, 60000)))
        val movement = third.settle().single()
        assertEquals("Ali", movement.from)
        assertEquals("Aya", movement.to)
        val change = bill.copy(paid = bill.paid + Movement("Aya", ME, 35000) + Movement("Ali", ME, 30000))
        assertEquals(ME, change.settle().single().from)
        assertEquals(5000L, change.settle().single().amount)
    }

    @Test fun partialMerchantPaymentCannotClose() {
        assertThrows(IllegalArgumentException::class.java) { bill.copy(paid = emptyList()).settle() }
    }

    @Test fun splitsConserveEveryMinorUnit() {
        for (size in 2..9) for (i in 1..150) {
            val b = bill.copy(people = listOf(ME) + (1 until size).map(Int::toString),
                items = listOf(Line("tea", i.toLong(), 3), Line("discount", -1L)),
                paid = listOf(Movement(ME, SHOP, i * 3L - 1)))
            assertEquals(b.total, b.shares().values.sum())
            assertTrue(b.copy(paid = b.paid + b.settle()).net().values.all { it == 0L })
        }
    }

    @Test fun editablePriceKeepsAllTheDigits() {
        assertEquals("6", 600L.editPrice("EGP"))
        assertEquals("60", 6000L.editPrice("EGP"))
        assertEquals(6000L, (600L.editPrice("EGP") + "0").itemPrice("EGP"))
        assertEquals(12050L, "١٢٠٫٥٠".itemPrice("EGP"))
        assertEquals(12050L, "120,50".itemPrice("EGP"))
        assertEquals(1250L, "۱۲٫۵".itemPrice("EGP"))
        assertEquals(50L, ".5".itemPrice("EGP"))
        assertEquals(1000L, "10".itemPrice("EGP"))
        assertEquals("100", 100L.editPrice("JPY"))
        assertEquals(12345L, "12.345".itemPrice("KWD"))
        assertNull("12.345".itemPrice("EGP"))
        assertNull("1.2.3".itemPrice("EGP"))
        assertNull("0".itemPrice("EGP"))
    }

    @Test fun liveTotalsReplaceOnlyTheEditedItemAndCountDiscounts() {
        val bananas = Line("موز", 600, 3)
        val lines = listOf(bananas, Line("موز", 1000), Line("خصم", -1000))
        assertEquals(ItemTotals(18000, 18000, 12000), itemTotals(lines, bananas, 6000, 3, 30000))
        assertEquals(ItemTotals(30000, 30000, 0), itemTotals(lines, bananas, 10000, 3, 30000))
        assertEquals(ItemTotals(30300, 30300, -300), itemTotals(lines, bananas, 10100, 3, 30000))
        assertEquals(ItemTotals(-200, 1600, null), itemTotals(lines, null, -100, 2, null))
        assertNull(itemTotals(lines, null, Long.MAX_VALUE, 2, 30000))
        assertNull(itemTotals(lines, null, Long.MAX_VALUE, 1, 30000))
        assertNull(itemTotals(emptyList(), null, -1, 1, Long.MAX_VALUE))
    }

    @Test fun currencyScaleAndDigits() {
        assertEquals(123456L, "١٬٢٣٤٫٥٦".minor("EGP"))
        assertEquals(123L, "۰.۱۲۳".minor("KWD"))
        assertEquals(1500L, "1,500".minor("JPY"))
        assertThrows(Exception::class.java) { "12,34".minor("EGP") }
        assertThrows(Exception::class.java) { "0.001".minor("EGP") }
        assertThrows(ArithmeticException::class.java) { listOf(Long.MAX_VALUE, 1L).total() }
    }

    @Test fun mixedLanguageTemplates() {
        val rule = Rule("Bank", "خصم {amount} EGP رسوم {fee} رصيد {balance} Ref {ref}", Kind.EXPENSE, "1")
        val input = "خصم ١٠٠ EGP رسوم ١٫٥٠ رصيد ٢٬٠٠٠ Ref A123"
        val result = requireNotNull(rule.parse(input, "EGP"))
        assertEquals(10000L, result.amount)
        assertEquals(150L, result.fee)
        assertEquals(200000L, result.balance)
        assertEquals("A123", result.reference)
        assertNull(rule.parse(input.replace("خصم", "إضافة"), "EGP"))
        assertNull(rule.parse(input.replace("١٠٠", "oops"), "EGP"))
        assertTrue(blocked("Your OTP is 12345"))
        assertTrue(blocked("رمز التحقق ١٢٣٤"))
    }

    @Test fun feeOnlyAndWeeklyBoundary() {
        val rule = Rule("Bank", "Tax: {fee}", Kind.FEE, "id")
        assertEquals(150L, rule.parse("Tax: 1.5", "EGP")?.fee)
        assertNull(rule.parse("Tax: 1.5 USD", "EGP"))
        assertEquals("2025-12-29", week(LocalDate.parse("2026-01-04")))
        assertEquals("2026-01-05", week(LocalDate.parse("2026-01-05")))
    }

    @Test fun arabicCtcKeepsDigitsInOrder() {
        assertEquals("المجموع ١٢٠٫٥٠", logicalText("١٢٠٫٥٠ عومجملا"))
        assertEquals("شاي", logicalText("ياش"))
        assertEquals("Tea 120.50", logicalText("Tea 120.50"))
    }

    @Test fun receiptRecognitionIsEditableAndExact() {
        val parsed = Receipt("EGP").extract(listOf(Reading("Shop", .94f),
            Reading("Tea 2 15.00 30.00", .99f), Reading("خصم ٥", .78f),
            Reading("إجمالي ٢٥", .98f)))
        assertEquals("Shop", parsed.merchant)
        assertEquals(2, parsed.lines.first().quantity)
        assertEquals(2500L, parsed.printedTotal)
        assertEquals(parsed.printedTotal, parsed.lines.sumOf { it.amount })
        assertTrue(parsed.lines.last().uncertain)
    }

    @Test fun snapshotEncryptionDetectsTamperingAndWrongPassword() {
        val salt = VaultCrypto.salt()
        val key = VaultCrypto.derive("independent test".toCharArray(), salt)
        val clear = codec.encodeToString(bill).toByteArray()
        val first = VaultCrypto.seal(key, salt, clear)
        assertFalse(first.contentEquals(VaultCrypto.seal(key, salt, clear)))
        assertArrayEquals(salt, VaultCrypto.header(first))
        assertEquals(bill, codec.decodeFromString<Bill>(String(VaultCrypto.open(key, first))))
        val wrong = VaultCrypto.derive(UUID.randomUUID().toString().toCharArray(), salt)
        assertThrows(AEADBadTagException::class.java) { VaultCrypto.open(wrong, first) }
        first[first.lastIndex] = (first.last() + 1).toByte()
        assertThrows(AEADBadTagException::class.java) { VaultCrypto.open(key, first) }
    }

    @Test fun suggestedFieldsKeepAccountSuffixesAndRecognizeArabicDigits() {
        listOf(
            "Card 4781 paid 120.00 EGP. Fee 2.00 EGP. Balance 878.00 EGP.",
            "بطاقة ٤٧٨١ تم خصم ١٢٠٫٠٠ جنيه. رسوم ٢٫٠٠ جنيه. الرصيد ٨٧٨٫٠٠ جنيه."
        ).forEach { body ->
            val pattern = suggestedPattern(body)
            assertTrue(pattern.contains("4781"))
            val parsed = requireNotNull(Rule("Bank", pattern, suggestedKind(body), "w").parse(body, "EGP"))
            assertEquals(12000L, parsed.amount)
            assertEquals(200L, parsed.fee)
            assertEquals(87800L, parsed.balance)
        }
        assertEquals(Kind.INCOME, suggestedKind("تم إيداع ١٠٠ جنيه"))
        assertFalse(suggestedPattern("Card 1234, last login 10:15").contains("{amount}"))
    }

    @Test fun reassigningAnAmountUsesTheNextMessagesValue() {
        val body = "Receipt 123 value 456 EGP"
        val corrected = body.reassign("Receipt {amount} value 456 EGP", 18, 21, "amount")
        assertEquals("Receipt 123 value {amount} EGP", corrected)
        val rule = Rule("Store", corrected, Kind.EXPENSE, "wallet")
        assertEquals(65400L, rule.parse("Receipt 123 value 654 EGP", "EGP")?.amount)
        assertNull(rule.parse("Receipt 999 value 654 EGP", "EGP"))
    }
}
