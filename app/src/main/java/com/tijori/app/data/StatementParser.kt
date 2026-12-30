package com.tijori.app.data

import java.io.InputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.round

data class StatementRow(
    val id: String,
    val sourceName: String,       // "NMB Bank" | "Laxmi Sunrise" | "eSewa" | "Khalti" | "Bank"
    val date: String,             // YYYY-MM-DD
    val timeLabel: String = "",
    val description: String,
    val debit: Double = 0.0,
    val credit: Double = 0.0,
    val balance: Double? = null,
    val referenceId: String = "",
    val counterpartyPhone: String = "",
    val isBankFee: Boolean = false,
    val isAtmWithdrawal: Boolean = false,
    val isCashbackOrRefund: Boolean = false
) {
    val direction: String get() = if (credit > debit) "CREDIT" else "DEBIT"
    val amount: Double get() = if (credit > debit) credit else debit
}

data class ParsedStatement(
    val sourceName: String,
    val fileName: String,
    val detectedOwnerPhone: String = "",
    val detectedOwnerName: String = "",
    val openingBalance: Double? = null,
    val closingBalance: Double? = null,
    val rows: List<StatementRow> = emptyList(),
    val isCreditCardStatement: Boolean = false,
    val ccStatementDate: String = "",
    val ccDueDate: String = "",
    val ccMinimumPayment: Double = 0.0,
    val ccPreviousBalance: Double = 0.0,
    val ccPurchasesTotal: Double = 0.0,
    val ccPaymentsTotal: Double = 0.0,
    val ccInterestCharges: Double = 0.0,
    val ccFeesCharges: Double = 0.0,
    val ccTotalOutstanding: Double = 0.0
)

/**
 * Pure-JVM multi-bank & multi-wallet statement parser tuned directly to:
 *  - NMB Bank selectable PDFs (dd-MMM-yyyy, balance-delta Debit/Credit inference, Fonepay ref + merchant extraction)
 *  - Laxmi Sunrise selectable PDFs (yyyy-MM-dd HH:mm:ss, glued S.N stripping after 2 decimals)
 *  - eSewa XLSX ("eSewa Report", native ZIP+XML, auto-detects owner phone, filters COMPLETE rows)
 *  - Khalti XLSX ("UserTransaction", native ZIP+XML, 18-column schema)
 */
object StatementParser {
    private val NMB_DATE_LINE = Regex("^(\\d{2}-[A-Za-z]{3}-\\d{4})$")
    private val MONEY_LINE = Regex("^([0-9,]+\\.\\d{2})$")
    private val FPQR_REF = Regex("FPQR:(\\d+)", RegexOption.IGNORE_CASE)
    private val WALLET_LOAD_PHONE = Regex("(?:ESEWA_LOAD|KHALTI[ _]LOAD)/(\\d{10})", RegexOption.IGNORE_CASE)
    private val LS_ROW_REGEX = Regex(
        "^(\\d{4}-\\d{2}-\\d{2})\\s+(\\d{2}:\\d{2}:\\d{2})\\s*(.+?)\\s+(-|[0-9,]+\\.\\d{2})\\s+(-|[0-9,]+\\.\\d{2})\\s+([0-9,]+\\.\\d{2})\\d*$"
    )

    private val FEE_KEYWORDS = listOf(
        "charge", "ibft_charge", "asba charge", "installment fee", "chg:", "fee of amount",
        "service charge", "service chg", "card fee", "sms fee", "annual fee", "renewal fee",
        "tds", "tax deducted"
    )

    private val INTEREST_OR_TDS_KEYWORDS = listOf(
        "interest", "int. paid", "int paid", "int credit", "saving int", "savings int",
        "tds", "tax deducted", "wht", "withholding tax", "int.pd", "int.cr"
    )

    private val SANIMA_INLINE_ROW = Regex(
        "^(\\d{4}[-/]\\d{2}[-/]\\d{2}|\\d{2}[-/][A-Za-z]{3}[-/]\\d{4}|\\d{2}/\\d{2}/\\d{4})\\s+(?:\\d{4}[-/]\\d{2}[-/]\\d{2}|\\d{2}[-/][A-Za-z]{3}[-/]\\d{4}|\\d{2}/\\d{2}/\\d{4})?\\s*(.+?)\\s+(-|[0-9,]+\\.\\d{2})\\s+(-|[0-9,]+\\.\\d{2})\\s+([0-9,]+\\.\\d{2})(?:\\s*(Cr|Dr))?$",
        RegexOption.IGNORE_CASE
    )
    private val SANIMA_SINGLE_AMT_ROW = Regex(
        "^(\\d{4}[-/]\\d{2}[-/]\\d{2}|\\d{2}[-/][A-Za-z]{3}[-/]\\d{4}|\\d{2}/\\d{2}/\\d{4})\\s+(.+?)\\s+([0-9,]+\\.\\d{2})\\s*(Cr|Dr)?\\s+([0-9,]+\\.\\d{2})(?:\\s*(Cr|Dr))?$",
        RegexOption.IGNORE_CASE
    )

    fun isFeeDescription(desc: String, txType: String = ""): Boolean {
        if (txType.equals("Fee", ignoreCase = true)) return true
        val l = desc.lowercase(Locale.US)
        return FEE_KEYWORDS.any { l.contains(it) }
    }

    fun isInterestOrTdsDesc(desc: String): Boolean {
        val l = desc.lowercase(Locale.US)
        return INTEREST_OR_TDS_KEYWORDS.any { l.contains(it) }
    }

    /**
     * Auto-detects NMB, Laxmi Sunrise, Sanima Bank, or Nabil CC from extracted PDF text and parses cleanly.
     */
    fun isCashbackOrRefundDesc(desc: String, txType: String = ""): Boolean {
        val l = desc.lowercase(Locale.US)
        val t = txType.lowercase(Locale.US)
        return t.contains("cashback") || t.contains("refund") || l.contains("cashback") || l.contains("refund")
    }

    fun parseBankPdfText(fullText: String, fileName: String): ParsedStatement {
        val upper = fullText.uppercase(Locale.US)
        return when {
            upper.contains("STATEMENT OF CREDIT CARD") || upper.contains("YOUR BILL SUMMARY") || upper.contains("TOTAL MINIMUM PAYMENT") ->
                parseNabilCcPdfText(fullText, fileName)
            upper.contains("SANIMA BANK") || (upper.contains("SANIMA") && upper.contains("STATEMENT")) ->
                parseSanimaPdfText(fullText, fileName)
            upper.contains("LAXMI SUNRISE") || upper.contains("ELECTRONIC ACCOUNT STATEMENT") || LS_ROW_REGEX.containsMatchIn(fullText) ->
                parseLaxmiSunrisePdfText(fullText, fileName)
            else ->
                parseNmbPdfText(fullText, fileName)
        }
    }

    /**
     * Sanima Bank PDF parser: handles both inline 2-column Debit/Credit/Balance statements
     * (dd-MMM-yyyy, yyyy-MM-dd, dd/MM/yyyy) and single-amount Dr/Cr or balance-delta layouts.
     */
    fun parseSanimaPdfText(fullText: String, fileName: String): ParsedStatement {
        val lines = fullText.lines().map { it.trim() }.filter { it.isNotBlank() }
        var openingBal: Double? = null
        var closingBal: Double? = null
        val rows = mutableListOf<StatementRow>()

        data class RawSanima(
            val date: String,
            val desc: String,
            val dr: Double?,
            val cr: Double?,
            val singleAmt: Double?,
            val crDrFlag: String,
            val bal: Double
        )
        val rawRows = mutableListOf<RawSanima>()

        for (line in lines) {
            if (line.contains("Opening Balance", ignoreCase = true) && openingBal == null) {
                Regex("([0-9,]+\\.\\d{2})").find(line)?.let { openingBal = parseNum(it.groupValues[1]) }
                continue
            }
            if (line.contains("Closing Balance", ignoreCase = true) && closingBal == null) {
                Regex("([0-9,]+\\.\\d{2})").find(line)?.let { closingBal = parseNum(it.groupValues[1]) }
                continue
            }
            val m2 = SANIMA_INLINE_ROW.matchEntire(line)
            if (m2 != null) {
                val iso = SmsBankParser.parseFlexibleDate(m2.groupValues[1]) ?: continue
                val desc = m2.groupValues[2].trim()
                val drStr = m2.groupValues[3]
                val crStr = m2.groupValues[4]
                val dr = if (drStr == "-") 0.0 else parseNum(drStr)
                val cr = if (crStr == "-") 0.0 else parseNum(crStr)
                val bal = parseNum(m2.groupValues[5])
                if (dr > 0.0 || cr > 0.0) {
                    rawRows.add(RawSanima(iso, desc, dr, cr, null, m2.groupValues[6], bal))
                }
                continue
            }
            val m1 = SANIMA_SINGLE_AMT_ROW.matchEntire(line)
            if (m1 != null) {
                val iso = SmsBankParser.parseFlexibleDate(m1.groupValues[1]) ?: continue
                val desc = m1.groupValues[2].trim()
                val amt = parseNum(m1.groupValues[3])
                val flag = m1.groupValues[4].uppercase(Locale.US)
                val bal = parseNum(m1.groupValues[5])
                if (amt > 0.0) {
                    rawRows.add(RawSanima(iso, desc, null, null, amt, flag, bal))
                }
            }
        }

        // Detect chronological order (oldest-first vs newest-first) for balance-delta fallback
        val oldestFirst = rawRows.size >= 2 && rawRows.first().date <= rawRows.last().date
        for (idx in rawRows.indices) {
            val r = rawRows[idx]
            val prevBal = if (oldestFirst) {
                if (idx > 0) rawRows[idx - 1].bal else openingBal
            } else {
                if (idx + 1 < rawRows.size) rawRows[idx + 1].bal else openingBal
            }
            val dr: Double
            val cr: Double
            if (r.dr != null && r.cr != null) {
                dr = r.dr
                cr = r.cr
            } else {
                val amt = r.singleAmt ?: 0.0
                val isCredit = when {
                    r.crDrFlag == "CR" -> true
                    r.crDrFlag == "DR" -> false
                    prevBal != null -> (r.bal - prevBal) > 0.005
                    else -> r.desc.contains("INTEREST", ignoreCase = true) ||
                        r.desc.contains("DEPOSIT", ignoreCase = true) ||
                        r.desc.contains("SALARY", ignoreCase = true) ||
                        r.desc.contains("CR", ignoreCase = true)
                }
                dr = if (!isCredit) amt else 0.0
                cr = if (isCredit) amt else 0.0
            }
            val refId = FPQR_REF.find(r.desc)?.groupValues?.get(1) ?: ""
            val phone = WALLET_LOAD_PHONE.find(r.desc)?.groupValues?.get(1) ?: ""
            val cleanDesc = prettifyNmbDesc(r.desc).ifBlank { if (cr > 0) "Deposit" else "Withdrawal" }
            rows.add(
                StatementRow(
                    id = "sanima_${r.date}_${idx}_${(dr + cr).toInt()}",
                    sourceName = "Sanima Bank",
                    date = r.date,
                    description = cleanDesc,
                    debit = dr,
                    credit = cr,
                    balance = r.bal,
                    referenceId = refId,
                    counterpartyPhone = phone,
                    isBankFee = isFeeDescription(r.desc),
                    isAtmWithdrawal = AtmCashEngine.isStatementAtmRow(r.desc),
                    isCashbackOrRefund = isCashbackOrRefundDesc(r.desc)
                )
            )
        }

        if (closingBal == null && rows.isNotEmpty()) {
            closingBal = if (oldestFirst) rows.last().balance else rows.first().balance
        }
        return ParsedStatement(
            sourceName = "Sanima Bank",
            fileName = fileName,
            openingBalance = openingBal,
            closingBalance = closingBal,
            rows = rows
        )
    }

    /**
     * NMB Bank PDF parser:
     * Raw text extracts each table cell on its own line:
     *   Date (dd-MMM-yyyy)
     *   Value Date (dd-MMM-yyyy)
     *   Description (1..3 wrapped lines)
     *   Amount (Debit OR Credit — empty column is omitted!)
     *   Balance
     * Because the empty Debit/Credit column is omitted, we infer exact Debit vs Credit using
     * adjacent Balance deltas (newest-first ordering: bal[i] = bal[i+1] - debit OR + credit)!
     */
    fun parseNmbPdfText(fullText: String, fileName: String): ParsedStatement {
        val lines = fullText.lines().map { it.trim() }.filter { it.isNotBlank() }

        var openingBal: Double? = null
        var closingBal: Double? = null
        for (i in lines.indices) {
            if (lines[i].equals("Opening Balance", ignoreCase = true)) {
                openingBal = findNextMoney(lines, i + 1)
            } else if (lines[i].equals("Closing Balance", ignoreCase = true)) {
                closingBal = findNextMoney(lines, i + 1)
            }
        }

        // Collect raw entries: (isoDate, description, amount, balance)
        data class RawNmb(val date: String, val desc: String, val amt: Double, val bal: Double)
        val rawList = mutableListOf<RawNmb>()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (NMB_DATE_LINE.matches(l) && i + 1 < lines.size && NMB_DATE_LINE.matches(lines[i + 1])) {
                val isoDate = SmsBankParser.parseFlexibleDate(l) ?: l
                var j = i + 2
                val descParts = mutableListOf<String>()
                val nums = mutableListOf<Double>()
                while (j < lines.size) {
                    val cur = lines[j]
                    if (NMB_DATE_LINE.matches(cur) && j + 1 < lines.size && NMB_DATE_LINE.matches(lines[j + 1])) {
                        break
                    }
                    if (cur.equals("Transaction Summary", ignoreCase = true) ||
                        cur.startsWith("This is computer generated", ignoreCase = true) ||
                        cur.startsWith("Thank you for choosing", ignoreCase = true) ||
                        cur.startsWith("any exception or objection", ignoreCase = true)
                    ) {
                        j++
                        if (cur.equals("Transaction Summary", ignoreCase = true)) break
                        continue
                    }
                    if (cur.all { it.isDigit() } && cur.length <= 2) {
                        j++; continue // page number
                    }
                    val mm = MONEY_LINE.matchEntire(cur)
                    if (mm != null) {
                        nums.add(parseNum(mm.groupValues[1]))
                        if (nums.size >= 2) {
                            j++
                            break
                        }
                    } else {
                        descParts.add(cur)
                    }
                    j++
                }
                if (nums.size >= 2) {
                    val amt = nums[0]
                    val bal = nums[1]
                    val desc = descParts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
                    if (amt > 0.0) rawList.add(RawNmb(isoDate, desc, amt, bal))
                }
                i = j
            } else {
                i++
            }
        }

        // Infer Debit vs Credit from running balance delta (NMB PDFs are newest-first!)
        val rows = mutableListOf<StatementRow>()
        for (idx in rawList.indices) {
            val cur = rawList[idx]
            val prevBal = if (idx + 1 < rawList.size) rawList[idx + 1].bal else openingBal
            val isCredit = if (prevBal != null) {
                val delta = cur.bal - prevBal
                delta > 0.005
            } else {
                cur.desc.contains("CR", ignoreCase = true) || cur.desc.contains("INTEREST", ignoreCase = true)
            }
            val refId = FPQR_REF.find(cur.desc)?.groupValues?.get(1) ?: ""
            val phone = WALLET_LOAD_PHONE.find(cur.desc)?.groupValues?.get(1) ?: ""
            val niceDesc = prettifyNmbDesc(cur.desc)
            rows.add(
                StatementRow(
                    id = "nmb_${cur.date}_${idx}_${cur.amt.toInt()}",
                    sourceName = "NMB Bank",
                    date = cur.date,
                    description = niceDesc,
                    debit = if (!isCredit) cur.amt else 0.0,
                    credit = if (isCredit) cur.amt else 0.0,
                    balance = cur.bal,
                    referenceId = refId,
                    counterpartyPhone = phone,
                    isBankFee = isFeeDescription(cur.desc),
                    isAtmWithdrawal = AtmCashEngine.isStatementAtmRow(cur.desc),
                    isCashbackOrRefund = isCashbackOrRefundDesc(cur.desc)
                )
            )
        }

        if (closingBal == null && rows.isNotEmpty()) closingBal = rows.first().balance
        return ParsedStatement(
            sourceName = "NMB Bank",
            fileName = fileName,
            openingBalance = openingBal,
            closingBalance = closingBal,
            rows = rows
        )
    }

    private fun prettifyNmbDesc(raw: String): String {
        // e.g. "FBS:D:FPQR:1485911635:9848032374: GLBBNPKA:ODAN SEK" -> "Fonepay QR · ODAN SEK"
        if (raw.contains("FPQR:", ignoreCase = true)) {
            val merchant = raw.substringAfterLast(":").trim()
            return if (merchant.isNotBlank() && merchant.length <= 30) "QR · $merchant" else "Fonepay QR"
        }
        return raw.take(75)
    }

    /**
     * Laxmi Sunrise PDF parser:
     * Handles rows like:
     *   "2026-12-21 13:16:17 chg: 250.00 - 757.071" -> date=2026-12-21, desc=chg:, debit=250.00, bal=757.07 (strips glued S.N!)
     */
    fun parseLaxmiSunrisePdfText(fullText: String, fileName: String): ParsedStatement {
        val lines = fullText.lines().map { it.trim() }.filter { it.isNotBlank() }
        var openingBal: Double? = null
        var closingBal: Double? = null
        val rows = mutableListOf<StatementRow>()

        for ((idx, line) in lines.withIndex()) {
            if (line.startsWith("Opening Balance", ignoreCase = true)) {
                Regex("([0-9,]+\\.\\d{2})").find(line)?.let { openingBal = parseNum(it.groupValues[1]) }
                continue
            }
            if (line.startsWith("Closing Balance", ignoreCase = true)) {
                Regex("([0-9,]+\\.\\d{2})").find(line)?.let { closingBal = parseNum(it.groupValues[1]) }
                continue
            }
            val m = LS_ROW_REGEX.matchEntire(line) ?: continue
            val isoDate = m.groupValues[1]
            val clock = m.groupValues[2]
            val desc = m.groupValues[3].trim()
            val withdrawStr = m.groupValues[4]
            val depositStr = m.groupValues[5]
            val bal = parseNum(m.groupValues[6])
            val dr = if (withdrawStr == "-") 0.0 else parseNum(withdrawStr)
            val cr = if (depositStr == "-") 0.0 else parseNum(depositStr)
            if (dr <= 0.0 && cr <= 0.0) continue

            rows.add(
                StatementRow(
                    id = "ls_${isoDate}_${idx}_${(dr + cr).toInt()}",
                    sourceName = "Laxmi Sunrise",
                    date = isoDate,
                    timeLabel = formatHms(clock),
                    description = desc.ifBlank { if (cr > 0) "Deposit" else "Withdrawal" },
                    debit = dr,
                    credit = cr,
                    balance = bal,
                    isBankFee = isFeeDescription(desc),
                    isAtmWithdrawal = AtmCashEngine.isStatementAtmRow(desc),
                    isCashbackOrRefund = isCashbackOrRefundDesc(desc)
                )
            )
        }
        if (closingBal == null && rows.isNotEmpty()) closingBal = rows.first().balance
        return ParsedStatement(
            sourceName = "Laxmi Sunrise",
            fileName = fileName,
            openingBalance = openingBal,
            closingBalance = closingBal,
            rows = rows
        )
    }

    /**
     * Native Pure-JVM XLSX parser (ZIP + XML, ZERO Apache POI bloat!).
     * Automatically distinguishes eSewa ("eSewa Report") vs Khalti ("UserTransaction").
     */
    fun parseXlsxStatement(input: InputStream, fileName: String): ParsedStatement {
        val grid = readFirstXlsxSheetGrid(input)
        if (grid.isEmpty()) {
            return ParsedStatement("Wallet", fileName)
        }

        // Detect Khalti ("Transaction ID" / "Amount(-) Rs" in Row 0)
        val firstRowLower = grid.first().map { it.lowercase(Locale.US).trim() }
        if (firstRowLower.any { it == "transaction id" } && firstRowLower.any { it.contains("amount(-)") }) {
            return parseKhaltiGrid(grid, fileName)
        }

        // Otherwise eSewa ("Reference Code" / "Date Time" / "Dr." / "Cr.")
        return parseEsewaGrid(grid, fileName)
    }

    private fun parseEsewaGrid(grid: List<List<String>>, fileName: String): ParsedStatement {
        var ownerPhone = ""
        var headerIdx = -1
        for (rIdx in grid.indices) {
            val row = grid[rIdx]
            if (row.size >= 2 && row[0].equals("Generated by", ignoreCase = true)) {
                ownerPhone = row[1].filter { it.isDigit() }.takeLast(10)
            }
            if (row.any { it.equals("Reference Code", ignoreCase = true) } &&
                row.any { it.equals("Dr.", ignoreCase = true) || it.equals("Dr", ignoreCase = true) }
            ) {
                headerIdx = rIdx
                break
            }
        }
        if (headerIdx < 0) return ParsedStatement("eSewa", fileName, detectedOwnerPhone = ownerPhone)

        val headers = grid[headerIdx].map { it.trim().lowercase(Locale.US) }
        fun colOf(vararg names: String): Int = headers.indexOfFirst { h -> names.any { h == it } }
        val cRef = colOf("reference code")
        val cDate = colOf("date time", "date")
        val cDesc = colOf("description")
        val cDr = colOf("dr.", "dr")
        val cCr = colOf("cr.", "cr")
        val cStatus = colOf("status")
        val cBal = colOf("balance (npr)", "balance")

        val rows = mutableListOf<StatementRow>()
        for (rIdx in (headerIdx + 1) until grid.size) {
            val row = grid[rIdx]
            if (row.isEmpty()) continue
            val firstCell = row.getOrNull(0)?.trim().orEmpty()
            if (firstCell.equals("Total", ignoreCase = true) || firstCell.equals("Pending", ignoreCase = true)) break

            val status = row.getOrNull(cStatus)?.trim().orEmpty()
            if (status.isNotBlank() && !status.equals("COMPLETE", ignoreCase = true)) continue

            val rawDt = row.getOrNull(cDate)?.trim().orEmpty()
            val isoDate = rawDt.take(10).takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: continue
            val clock = rawDt.drop(11).take(8)
            val desc = row.getOrNull(cDesc)?.trim().orEmpty()
            val dr = parseNum(row.getOrNull(cDr).orEmpty())
            val cr = parseNum(row.getOrNull(cCr).orEmpty())
            val bal = row.getOrNull(cBal)?.takeIf { it.isNotBlank() }?.let { parseNum(it) }
            val ref = row.getOrNull(cRef)?.trim().orEmpty()
            if (dr <= 0.0 && cr <= 0.0) continue

            rows.add(
                StatementRow(
                    id = "esewa_${ref.ifBlank { "${isoDate}_$rIdx" }}_${(dr + cr).toInt()}",
                    sourceName = "eSewa",
                    date = isoDate,
                    timeLabel = formatHms(clock),
                    description = desc,
                    debit = dr,
                    credit = cr,
                    balance = bal,
                    referenceId = ref,
                    isBankFee = isFeeDescription(desc),
                    isAtmWithdrawal = AtmCashEngine.isStatementAtmRow(desc),
                    isCashbackOrRefund = isCashbackOrRefundDesc(desc)
                )
            )
        }
        return ParsedStatement(
            sourceName = "eSewa",
            fileName = fileName,
            detectedOwnerPhone = ownerPhone,
            closingBalance = rows.firstOrNull()?.balance,
            rows = rows
        )
    }

    private fun parseKhaltiGrid(grid: List<List<String>>, fileName: String): ParsedStatement {
        val headers = grid[0].map { it.trim().lowercase(Locale.US) }
        fun colOf(vararg names: String): Int = headers.indexOfFirst { h -> names.any { h == it } }
        val cId = colOf("transaction id")
        val cType = colOf("transaction type")
        val cState = colOf("transaction state")
        val cDate = colOf("transaction date")
        val cTime = colOf("transaction time")
        val cService = colOf("service")
        val cDesc = colOf("description")
        val cFrom = colOf("from")
        val cTo = colOf("to")
        val cRemarks = colOf("remarks")
        val cDr = colOf("amount(-) rs")
        val cCr = colOf("amount(+) rs")
        val cBal = colOf("balance")

        var ownerPhone = ""
        val rows = mutableListOf<StatementRow>()
        for (rIdx in 1 until grid.size) {
            val row = grid[rIdx]
            if (row.isEmpty()) continue
            val state = row.getOrNull(cState)?.trim().orEmpty()
            if (state.equals("Failed", ignoreCase = true) || state.equals("Cancelled", ignoreCase = true)) continue

            val isoDate = row.getOrNull(cDate)?.trim()?.take(10)?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: continue
            val clock = row.getOrNull(cTime)?.trim().orEmpty()
            val txType = row.getOrNull(cType)?.trim().orEmpty()
            val svc = row.getOrNull(cService)?.trim().orEmpty()
            val desc = row.getOrNull(cDesc)?.trim().orEmpty()
            val remarks = row.getOrNull(cRemarks)?.trim().orEmpty()
            val fromStr = row.getOrNull(cFrom)?.trim().orEmpty()
            val toStr = row.getOrNull(cTo)?.trim().orEmpty()

            if (ownerPhone.isBlank()) {
                Regex("\\((\\d{10})\\)").find(fromStr)?.let { ownerPhone = it.groupValues[1] }
            }

            val dr = parseNum(row.getOrNull(cDr).orEmpty())
            val cr = parseNum(row.getOrNull(cCr).orEmpty())
            val bal = row.getOrNull(cBal)?.takeIf { it.isNotBlank() }?.let { parseNum(it) }
            val txId = row.getOrNull(cId)?.trim().orEmpty()
            if (dr <= 0.0 && cr <= 0.0) continue

            val label = buildString {
                if (desc.isNotBlank()) append(desc)
                else if (svc.isNotBlank()) append("$svc · $txType")
                else append(txType.ifBlank { "Khalti transaction" })
                if (remarks.isNotBlank() && !desc.contains(remarks, ignoreCase = true) && remarks.length <= 25) {
                    append(" ($remarks)")
                }
            }.take(80)

            rows.add(
                StatementRow(
                    id = "khalti_${txId.ifBlank { "${isoDate}_$rIdx" }}",
                    sourceName = "Khalti",
                    date = isoDate,
                    timeLabel = formatHms(clock),
                    description = label,
                    debit = dr,
                    credit = cr,
                    balance = bal,
                    referenceId = txId,
                    isBankFee = isFeeDescription(label, txType),
                    isAtmWithdrawal = AtmCashEngine.isStatementAtmRow(label),
                    isCashbackOrRefund = isCashbackOrRefundDesc(label, txType)
                )
            )
        }
        return ParsedStatement(
            sourceName = "Khalti",
            fileName = fileName,
            detectedOwnerPhone = ownerPhone,
            closingBalance = rows.firstOrNull()?.balance,
            rows = rows
        )
    }

    /**
     * Minimal, pure-JVM OOXML (.xlsx) worksheet reader using ZipInputStream + DOM XML parser.
     */
    private fun readFirstXlsxSheetGrid(input: InputStream): List<List<String>> {
        var sharedStringsBytes: ByteArray? = null
        var sheet1Bytes: ByteArray? = null

        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name == "xl/sharedStrings.xml") {
                    sharedStringsBytes = zis.readBytes()
                } else if (sheet1Bytes == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")) {
                    sheet1Bytes = zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        val sBytes = sheet1Bytes ?: return emptyList()

        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val sharedStrings = mutableListOf<String>()
        if (sharedStringsBytes != null) {
            val doc = dbf.newDocumentBuilder().parse(sharedStringsBytes!!.inputStream())
            val siNodes = doc.getElementsByTagName("si")
            for (i in 0 until siNodes.length) {
                val si = siNodes.item(i)
                sharedStrings.add(si.textContent ?: "")
            }
        }

        val sheetDoc = dbf.newDocumentBuilder().parse(sBytes.inputStream())
        val rowNodes = sheetDoc.getElementsByTagName("row")
        val out = mutableListOf<List<String>>()

        for (r in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(r) as? org.w3c.dom.Element ?: continue
            val cellNodes = rowEl.getElementsByTagName("c")
            val cells = mutableMapOf<Int, String>()
            var maxCol = -1
            for (c in 0 until cellNodes.length) {
                val cEl = cellNodes.item(c) as? org.w3c.dom.Element ?: continue
                val ref = cEl.getAttribute("r")
                val colIdx = colLettersToIndex(ref.takeWhile { it.isLetter() })
                if (colIdx > maxCol) maxCol = colIdx
                val type = cEl.getAttribute("t")
                val valueText = when (type) {
                    "s" -> {
                        val idx = cEl.getElementsByTagName("v").item(0)?.textContent?.trim()?.toIntOrNull()
                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                    }
                    "inlineStr" -> cEl.textContent ?: ""
                    else -> cEl.getElementsByTagName("v").item(0)?.textContent ?: ""
                }
                cells[colIdx] = valueText.trim()
            }
            if (maxCol >= 0) {
                out.add((0..maxCol).map { cells[it] ?: "" })
            }
        }
        return out
    }

    private fun colLettersToIndex(letters: String): Int {
        var idx = 0
        for (ch in letters.uppercase(Locale.US)) {
            idx = idx * 26 + (ch - 'A' + 1)
        }
        return (idx - 1).coerceAtLeast(0)
    }

    private fun findNextMoney(lines: List<String>, startIdx: Int): Double? {
        for (k in startIdx until kotlin.math.min(lines.size, startIdx + 4)) {
            val m = MONEY_LINE.matchEntire(lines[k])
            if (m != null) return parseNum(m.groupValues[1])
        }
        return null
    }

    private fun parseNum(raw: String): Double {
        val v = raw.replace(",", "").trim().toDoubleOrNull() ?: 0.0
        return if (v.isFinite()) round(abs(v) * 100.0) / 100.0 else 0.0
    }

    private fun formatHms(hms: String): String {
        return try {
            val p = hms.split(":")
            val hr = p[0].toInt()
            val mn = p[1].toInt()
            val ampm = if (hr >= 12) "PM" else "AM"
            val h12 = if (hr == 0) 12 else if (hr > 12) hr - 12 else hr
            "$h12:${mn.toString().padStart(2, '0')} $ampm"
        } catch (ignored: Exception) { "" }
    }

    private val NABIL_CC_DATE = Regex("([A-Z][a-z]{2}\\s+\\d{1,2},\\s+\\d{4})")
    private val NABIL_CC_ROW = Regex(
        "([A-Z][a-z]{2}\\s+\\d{1,2},\\s+\\d{4})\\s+([A-Z][a-z]{2}\\s+\\d{1,2},\\s+\\d{4})\\s+(.+?)\\s+(ACT_\\w+|\\w{6,})\\s+NPR\\s*([0-9,]+\\.\\d{2})\\s+([0-9,]+\\.\\d{2})"
    )

    private fun parseMonthDayYear(raw: String): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        return try {
            val fmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
            LocalDate.parse(clean, fmt).toString()
        } catch (ignored: Exception) {
            SmsBankParser.parseFlexibleDate(clean) ?: clean
        }
    }

    /**
     * Parses Monthly Nabil Credit Card PDF text (e.g. Statement Date Nov 25, 2026 / Due Date Dec 10, 2026).
     * Strictly uses TRANSACTION DATE (column 1), NOT Posted Date (column 2), so rows match SMS & Tijori!
     */
    fun parseNabilCcPdfText(fullText: String, fileName: String): ParsedStatement {
        val flat = fullText.replace("\r", "\n")

        fun extractSummaryAmount(label: String): Double {
            val re = Regex("$label\\s*[:\\s]*(?:NPR\\s*)?([0-9,]+\\.\\d{2})", RegexOption.IGNORE_CASE)
            return re.find(flat)?.groupValues?.get(1)?.let { parseNum(it) } ?: 0.0
        }

        fun extractSummaryDate(label: String): String {
            val re = Regex("$label\\s*[:\\s]*([A-Z][a-z]{2}\\s+\\d{1,2},\\s+\\d{4})", RegexOption.IGNORE_CASE)
            return re.find(flat)?.groupValues?.get(1)?.let { parseMonthDayYear(it) } ?: ""
        }

        val stmtDate = extractSummaryDate("Statement Date")
        val dueDate = extractSummaryDate("Payment Due Date")
        val totalOut = extractSummaryAmount("Total Outstanding Balance")
        val minPay = extractSummaryAmount("Total Minimum Payment")

        // Middle summary strip: Previous Balance, Purchases & Advances, Payments & Credits, Interest, Fees, Total Outstandings
        var prevBal = 0.0; var purchases = 0.0; var payments = 0.0; var interest = 0.0; var fees = 0.0
        val stripIdx = flat.indexOf("PREVIOUS", ignoreCase = true)
        if (stripIdx >= 0) {
            val snippet = flat.substring(stripIdx, kotlin.math.min(flat.length, stripIdx + 320))
            val nums = Regex("([0-9,]+\\.\\d{2})").findAll(snippet).map { parseNum(it.groupValues[1]) }.toList()
            if (nums.size >= 6) {
                prevBal = nums[0]
                purchases = nums[1]
                payments = nums[2]
                interest = nums[3]
                fees = nums[4]
            }
        }

        // Collapse multi-line wrapped descriptions inside the transaction table
        val singleLine = flat.replace("\n", " ").replace(Regex("\\s+"), " ")
        val rows = mutableListOf<StatementRow>()
        for ((idx, m) in NABIL_CC_ROW.findAll(singleLine).withIndex()) {
            val txnDateIso = parseMonthDayYear(m.groupValues[1]) // TRANSACTION DATE (not Posted Date!)
            val rawDesc = m.groupValues[3].trim()
            val ref = m.groupValues[4].trim()
            val amt = parseNum(m.groupValues[5])
            if (amt <= 0.0) continue

            val isPaymentCredit = rawDesc.contains("Payment Credit", ignoreCase = true) ||
                rawDesc.contains("Payment Received", ignoreCase = true)
            val isRefundOrCb = isCashbackOrRefundDesc(rawDesc) ||
                rawDesc.contains("reversal", ignoreCase = true) ||
                rawDesc.contains("credit adjustment", ignoreCase = true)
            val isCreditRow = isPaymentCredit || isRefundOrCb
            val cleanDesc = rawDesc
                .replace(Regex("^Card number:\\s*[0-9*xX]+,\\s*(?:Purchase|Payment|Refund|Credit),\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex(",\\s*\\d{6,}$"), "")
                .trim()
                .ifBlank {
                    when {
                        isPaymentCredit -> "Card Payment Credit"
                        isRefundOrCb -> "Card Refund / Cashback"
                        else -> "Card Purchase"
                    }
                }

            rows.add(
                StatementRow(
                    id = "nabilcc_${txnDateIso}_${idx}_${amt.toInt()}",
                    sourceName = "Nabil Credit Card",
                    date = txnDateIso,
                    description = cleanDesc,
                    debit = if (!isCreditRow) amt else 0.0,
                    credit = if (isCreditRow) amt else 0.0,
                    referenceId = ref,
                    isBankFee = isFeeDescription(cleanDesc),
                    isCashbackOrRefund = isRefundOrCb && !isPaymentCredit
                )
            )
        }

        return ParsedStatement(
            sourceName = "Nabil Credit Card",
            fileName = fileName,
            openingBalance = prevBal,
            closingBalance = if (totalOut > 0.0) totalOut else purchases,
            rows = rows,
            isCreditCardStatement = true,
            ccStatementDate = stmtDate,
            ccDueDate = dueDate,
            ccMinimumPayment = minPay,
            ccPreviousBalance = prevBal,
            ccPurchasesTotal = purchases,
            ccPaymentsTotal = payments,
            ccInterestCharges = interest,
            ccFeesCharges = fees,
            ccTotalOutstanding = totalOut
        )
    }

}
