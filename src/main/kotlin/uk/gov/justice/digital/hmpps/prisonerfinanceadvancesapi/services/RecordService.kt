package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.services

import com.nimbusds.oauth2.sdk.util.ListUtils
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.clients.GeneralLedgerApiClient
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.exceptions.CustomException
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.PostingType
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvancePaymentEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceRecordEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceWriteOffEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.generalledger.CreatePostingRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.generalledger.CreateTransactionRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceMigrationRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceUpdateRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceWriteOffRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRecordRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRepaymentRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AccountAdvanceBalanceResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceBalanceResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvancePrisonerRepaymentResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRecordResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRepaymentResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.PagedResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvancePaymentRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvancePaymentsAndWriteOffRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceRecordRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceWriteOffRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.MigrationBalanceRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.utils.toPageResponse
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

@Service
class RecordService(
  private val advanceRecordRepository: AdvanceRecordRepository,
  private val advancePaymentRepository: AdvancePaymentRepository,
  private val insertService: InsertService,
  private val generalLedgerApiClient: GeneralLedgerApiClient,
  private val accountResolver: GeneralLedgerAccountResolver,
  private val advanceWriteOffRepository: AdvanceWriteOffRepository,
  private val advancePaymentsAndWriteOffRepository: AdvancePaymentsAndWriteOffRepository,
  private val migrationBalanceRepository: MigrationBalanceRepository,
) {
  private val prisonSubAccountRefAdvances = "1502:ADV"
  private val prisonerSubAccountRefAdvances = "SPENDS"

  private fun postAdvanceCreditToPrisonerTransaction(
    createAdvanceRecordRequest: CreateAdvanceRecordRequest,
    idempotencyKey: UUID,
  ): UUID {
    val prisonAccount = accountResolver.resolveSubAccount(
      createAdvanceRecordRequest.prisonID,
      prisonSubAccountRefAdvances,
    )

    val prisonerAccount = accountResolver.resolveSubAccount(
      createAdvanceRecordRequest.prisonNumber,
      prisonerSubAccountRefAdvances,
    )

    return generalLedgerApiClient.postTransaction(
      CreateTransactionRequest(
        reference = createAdvanceRecordRequest.reference ?: "",
        description = createAdvanceRecordRequest.comment ?: "",
        timestamp = createAdvanceRecordRequest.createdOn,
        amount = createAdvanceRecordRequest.amount,
        entrySequence = 1,
        postings = listOf(
          CreatePostingRequest(
            subAccountId = prisonAccount,
            type = CreatePostingRequest.Type.DR,
            amount = createAdvanceRecordRequest.amount,
            entrySequence = 1,
          ),
          CreatePostingRequest(
            subAccountId = prisonerAccount,
            type = CreatePostingRequest.Type.CR,
            amount = createAdvanceRecordRequest.amount,
            entrySequence = 2,
          ),
        ),
        legacyTransactionId = createAdvanceRecordRequest.legacyTransactionId,
      ),
      idempotencyKey = idempotencyKey,
    )
  }

  fun postAdvanceRepaymentTransaction(
    createAdvanceRepaymentRequest: CreateAdvanceRepaymentRequest,
    prisonId: String,
    prisonNumber: String,
    idempotencyKey: UUID,
  ): UUID {
    val prisonAccount = accountResolver.resolveSubAccount(
      prisonId,
      prisonSubAccountRefAdvances,
    )

    val prisonerAccount = accountResolver.resolveSubAccount(
      prisonNumber,
      prisonerSubAccountRefAdvances,
    )
    return generalLedgerApiClient.postTransaction(
      CreateTransactionRequest(
        reference = "",
        description = createAdvanceRepaymentRequest.description,
        timestamp = createAdvanceRepaymentRequest.createdAt,
        amount = createAdvanceRepaymentRequest.amount,
        entrySequence = createAdvanceRepaymentRequest.entrySequence.toLong(),
        postings = listOf(
          CreatePostingRequest(
            subAccountId = if (createAdvanceRepaymentRequest.prisonerPostingType == PostingType.DR) prisonerAccount else prisonAccount,
            type = CreatePostingRequest.Type.DR,
            amount = createAdvanceRepaymentRequest.amount,
            entrySequence = 1,
          ),
          CreatePostingRequest(
            subAccountId = if (createAdvanceRepaymentRequest.prisonerPostingType == PostingType.CR) prisonerAccount else prisonAccount,
            type = CreatePostingRequest.Type.CR,
            amount = createAdvanceRepaymentRequest.amount,
            entrySequence = 2,
          ),
        ),
        legacyTransactionId = createAdvanceRepaymentRequest.legacyTransactionId,
      ),
      idempotencyKey = idempotencyKey,
    )
  }

  fun createAdvanceRecord(
    createAdvanceRecordRequest: CreateAdvanceRecordRequest,
    idempotencyKey: UUID,
  ): AdvanceRecordResponse {
    val transactionGLId = postAdvanceCreditToPrisonerTransaction(
      createAdvanceRecordRequest = createAdvanceRecordRequest,
      idempotencyKey = idempotencyKey,
    )

    val advanceRecordEntity = createAdvanceRecordRequest.toAdvanceRecordEntity()
    val advancePaymentEntity = AdvancePaymentEntity(
      advanceRecord = advanceRecordEntity,
      transactionId = transactionGLId,
      prisonerPostingType = PostingType.CR,
      amount = advanceRecordEntity.amount,
      timestamp = advanceRecordEntity.createdOn,
      createdBy = advanceRecordEntity.createdBy,
      idempotencyKey = idempotencyKey,
    )

    lateinit var advance: AdvanceRecordEntity
    try {
      advance = insertService.saveAdvanceAndPayment(
        advanceRecordEntity,
        advancePaymentEntity,
      ).advanceRecord
    } catch (e: DataIntegrityViolationException) {
      val isDuplicateAdvancePayment = e.message?.contains("uc_advance_record_payments_transaction_id") == true
      val isDuplicateAdvance = e.message?.contains("uc_advance_records_legacy_payment_profile_id") == true
      if (isDuplicateAdvancePayment || isDuplicateAdvance) {
        // Note: failure can occur here if an idempotency key is reused for a different payment profile ID
        advancePaymentRepository.findByTransactionId(advancePaymentEntity.transactionId)
          ?: throw CustomException(message = "Could not find advance transaction by ID, but duplicate detected", HttpStatus.BAD_REQUEST)
        advance = advanceRecordRepository.getAdvanceRecordByLegacyPaymentProfileId(advanceRecordEntity.legacyPaymentProfileId)
          ?: throw CustomException("Could not find advance by legacy payment profile id", HttpStatus.BAD_REQUEST)
      } else {
        throw e
      }
    }

    return AdvanceRecordResponse.fromEntity(advance, transactionGLId)
  }

  fun getAdvances(prisonNumber: String, pageSize: Int, pageNumber: Int): PagedResponse<AdvanceRecordResponse> {
    val zeroIndexedPage: Int = pageNumber - 1

    val pagedRequest = PageRequest.of(
      zeroIndexedPage,
      pageSize,
      Sort.by(
        Sort.Order.desc("createdOn"),
        Sort.Order.desc("id"),
      ),
    )

    val result = advanceRecordRepository.findByPrisonNumber(prisonNumber, pagedRequest)

    return result.toPageResponse { content ->
      content.map { AdvanceRecordResponse.fromEntity(it) }
    }
  }

  private fun applyPostingType(postingType: PostingType, amount: Long): Long {
    if (postingType == PostingType.CR) return amount
    return -amount
  }

  fun calculateAdvanceBalance(advance: AdvanceRecordEntity): Long {
    val migratedBalance = migrationBalanceRepository.findByAdvanceRecordId(advance.id)
    val migratedBalanceAmount = migratedBalance?.amountOutstanding ?: 0

    val repayments = migratedBalance?.let {
      advancePaymentRepository.findByAdvanceRecordIdAndTimestampAfter(advance.id, it.timestamp)
    } ?: advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advance.id)

    val writeOffs = migratedBalance?.let {
      advanceWriteOffRepository.findByAdvanceRecordIdAndCreatedAtAfter(advance.id, it.timestamp)
    } ?: advanceWriteOffRepository.findByAdvanceRecordId(advance.id)

    val totalWriteOffAmount = writeOffs.sumOf {
      applyPostingType(it.writeOffAccountPostingType, it.amount)
    }

    val totalRepaymentAmount = repayments.sumOf {
      applyPostingType(it.prisonerPostingType, it.amount)
    }

    return migratedBalanceAmount + totalRepaymentAmount + totalWriteOffAmount
  }

  private val ukZone: ZoneId = ZoneId.of("Europe/London")
  private fun getNextRepaymentDay(repaymentStartDate: Instant): LocalDate {
    val localDate: LocalDate = repaymentStartDate.atZone(ukZone).toLocalDate()
    val dayOfWeek: DayOfWeek = localDate.dayOfWeek
    return localDate.with(TemporalAdjusters.next(dayOfWeek))
  }

  fun getAdvanceBalance(advanceId: UUID): AdvanceBalanceResponse {
    val advance = advanceRecordRepository.getAdvanceRecordEntityById(advanceId)
      ?: throw CustomException("Advance record not found", HttpStatus.NOT_FOUND)

    if (advance.status != AdvanceStatus.ACTIVE) {
      return AdvanceBalanceResponse(
        advanceAmount = advance.amount,
        balanceOutstanding = 0,
        weeklyPaymentAmount = advance.repaymentAmount,
        remainingPayments = 0,
        nextPaymentDate = null,
        status = advance.status,
      )
    }

    val outstandingBalance = calculateAdvanceBalance(advance)
    val nextPaymentDate = getNextRepaymentDay(advance.repaymentStartDate)

    return AdvanceBalanceResponse(
      advanceAmount = advance.amount,
      balanceOutstanding = outstandingBalance,
      weeklyPaymentAmount = advance.repaymentAmount,
      remainingPayments = Math.ceilDiv(outstandingBalance, advance.repaymentAmount),
      nextPaymentDate = nextPaymentDate,
      status = advance.status,
    )
  }

  private fun updateAdvanceStatusForRepayment(
    currentAdvanceBalance: Long,
    repaymentRequest: CreateAdvanceRepaymentRequest,
    advance: AdvanceRecordEntity,
  ): AdvanceRecordEntity {
    val updatedAdvanceBalance = currentAdvanceBalance + applyPostingType(repaymentRequest.prisonerPostingType, repaymentRequest.amount)
    if (updatedAdvanceBalance == 0L) {
      advance.updatedAt = Instant.now()
      advance.status = AdvanceStatus.REPAID
    }
    if (updatedAdvanceBalance < 0L) {
      throw CustomException("Repayments cannot exceed the balance of the advance record", HttpStatus.BAD_REQUEST)
    }
    if (updatedAdvanceBalance > 0L && advance.status != AdvanceStatus.ACTIVE) {
      advance.updatedAt = Instant.now()
      advance.status = AdvanceStatus.ACTIVE
    }
    return advance
  }

  fun repayAdvance(repaymentRequest: CreateAdvanceRepaymentRequest, advanceId: UUID, idempotencyKey: UUID): AdvanceRepaymentResponse {
    var advance = advanceRecordRepository.getAdvanceRecordEntityById(advanceId)
      ?: throw CustomException("Advance record not found", status = HttpStatus.NOT_FOUND)

    // skip method if payment already exists for this idempotency key
    val existingAdvancePayment = advancePaymentRepository.findByIdempotencyKey(idempotencyKey)
    if (existingAdvancePayment != null) {
      return existingAdvancePayment.toResponse(
        legacyTransactionId = repaymentRequest.legacyTransactionId,
        description = repaymentRequest.description,
        entrySequence = repaymentRequest.entrySequence,
      )
    }

    if (repaymentRequest.prisonerPostingType == PostingType.DR &&
      (advance.status == AdvanceStatus.REPAID || advance.status == AdvanceStatus.WRITTEN_OFF)
    ) {
      throw CustomException("Cannot repay an advance with the status of ${advance.status}", HttpStatus.BAD_REQUEST)
    }

    val currentAdvanceBalance = calculateAdvanceBalance(advance)

    if (
      repaymentRequest.prisonerPostingType == PostingType.CR &&
      (repaymentRequest.amount + currentAdvanceBalance) > advance.amount
    ) {
      throw CustomException(
        "Amount outstanding cannot be greater than issued amount: refund amount: ${repaymentRequest.amount}, outstanding amount: $currentAdvanceBalance, advance amount: ${advance.amount}",
        HttpStatus.BAD_REQUEST,
      )
    }

    advance = updateAdvanceStatusForRepayment(
      currentAdvanceBalance = currentAdvanceBalance,
      repaymentRequest,
      advance,
    )

    val glTransactionId = postAdvanceRepaymentTransaction(
      createAdvanceRepaymentRequest = repaymentRequest,
      prisonId = advance.prisonID,
      prisonNumber = advance.prisonNumber,
      idempotencyKey = idempotencyKey,
    )
    var advancePayment: AdvancePaymentEntity
    try {
      advancePayment = insertService.saveAdvanceAndPayment(
        advance,
        AdvancePaymentEntity(
          advanceRecord = advance,
          transactionId = glTransactionId,
          prisonerPostingType = repaymentRequest.prisonerPostingType,
          amount = repaymentRequest.amount,
          timestamp = repaymentRequest.createdAt,
          createdBy = repaymentRequest.createdBy,
          idempotencyKey = idempotencyKey,
        ),
      ).advancePayment
    } catch (e: DataIntegrityViolationException) {
      val isDuplicatedRepayment = e.message?.contains("uc_advance_record_payments_transaction_id") == true
      if (isDuplicatedRepayment) {
        advancePayment = advancePaymentRepository.findByTransactionId(glTransactionId)!!
      } else {
        throw e
      }
    }

    return advancePayment.toResponse(
      legacyTransactionId = repaymentRequest.legacyTransactionId,
      description = repaymentRequest.description,
      entrySequence = repaymentRequest.entrySequence,
    )
  }

  @Transactional(rollbackFor = [Exception::class, Error::class])
  fun writeOffAdvance(advanceId: UUID, request: AdvanceWriteOffRequest, idempotencyKey: UUID?): AdvanceRecordResponse {
    var advance = advanceRecordRepository.getAdvanceRecordEntityById(advanceId)
      ?: throw CustomException("Advance record not found", status = HttpStatus.NOT_FOUND)

    // TODO make this not nullable as soon as Syscon updates their implementation
    val existingWriteOff = idempotencyKey?.let { advanceWriteOffRepository.getAdvanceWriteOffEntitiesByIdempotencyKey(idempotencyKey) }
    if (existingWriteOff != null) {
      return AdvanceRecordResponse.fromEntity(advance)
    }

    if (request.writeOffAccountPostingType == PostingType.DR && advance.status != AdvanceStatus.ACTIVE) {
      throw CustomException("Cannot write off an advance record that is not active", HttpStatus.BAD_REQUEST)
    }

    val outStandingBalance = calculateAdvanceBalance(advance)

    if (request.writeOffAccountPostingType == PostingType.DR && outStandingBalance < request.writtenOffAmount) {
      throw CustomException("Write off amount should be less then or equal to the outstanding balance", HttpStatus.BAD_REQUEST)
    }

    if (request.writeOffAccountPostingType == PostingType.CR && outStandingBalance + request.writtenOffAmount > advance.amount) {
      throw CustomException("Write off refund can not make the balance greater than the initial advance amount, outstandingBalance $outStandingBalance, advance amount ${advance.amount} writeOffRefund ${request.writtenOffAmount}", HttpStatus.BAD_REQUEST)
    }

    advanceWriteOffRepository.save(
      AdvanceWriteOffEntity(
        advanceRecordId = advanceId,
        amount = request.writtenOffAmount,
        createdBy = request.writtenOffBy,
        createdAt = request.writeOffDateTime,
        writeOffAccountPostingType = request.writeOffAccountPostingType,
        idempotencyKey = idempotencyKey,
      ),
    )

    if (request.writeOffAccountPostingType == PostingType.DR && outStandingBalance == request.writtenOffAmount) {
      advance = advanceRecordRepository.save(
        advance.copy(
          status = AdvanceStatus.WRITTEN_OFF,
          updatedAt = Instant.now(),
        ),
      )
    }

    if (request.writeOffAccountPostingType == PostingType.CR && advance.status != AdvanceStatus.ACTIVE) {
      advance = advanceRecordRepository.save(
        advance.copy(
          status = AdvanceStatus.ACTIVE,
          updatedAt = Instant.now(),
        ),
      )
    }

    return AdvanceRecordResponse.fromEntity(advance)
  }

  fun getAccountAdvanceBalance(prisonNumber: String): AccountAdvanceBalanceResponse {
    val allActiveAdvances = advanceRecordRepository.findAdvanceRecordEntitiesByPrisonNumberAndStatus(prisonNumber, AdvanceStatus.ACTIVE)

    val totalActiveAdvanceAmount = allActiveAdvances.sumOf { it.amount }
    val totalActiveOutstandingBalance = allActiveAdvances.sumOf { calculateAdvanceBalance(it) }
    val totalActiveWeeklyPaymentAmount = allActiveAdvances.sumOf { it.repaymentAmount }

    return AccountAdvanceBalanceResponse(
      advancesAmount = totalActiveAdvanceAmount,
      balancesOutstanding = totalActiveOutstandingBalance,
      weeklyPaymentAmount = totalActiveWeeklyPaymentAmount,
      advanceCount = allActiveAdvances.size,
    )
  }

  fun getPrisonerRepayments(advanceId: UUID, pageNumber: Int, pageSize: Int): PagedResponse<AdvancePrisonerRepaymentResponse> {
    val advanceRecord = advanceRecordRepository.getAdvanceRecordEntityById(advanceId)
      ?: throw CustomException("No record found for id $advanceId", HttpStatus.NOT_FOUND)

    val advanceRepayments = advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId)
    val advanceWriteOffs = advanceWriteOffRepository.findByAdvanceRecordId(advanceId)

    val advanceWriteOffsAsResponse = advanceWriteOffs.map {
      AdvancePrisonerRepaymentResponse(
        id = it.id,
        advanceId = advanceId,
        amount = it.amount,
        createdAt = it.createdAt,
        createdBy = it.createdBy,
        description = if (it.writeOffAccountPostingType == PostingType.DR) "Written off" else "Reversal written off",
        location = advanceRecord.prisonID,
        postingType = it.writeOffAccountPostingType,
      )
    }

    val advanceRepaymentsAsResponse = advanceRepayments.map {
      AdvancePrisonerRepaymentResponse(
        id = it.id,
        advanceId = advanceId,
        createdAt = it.timestamp,
        amount = it.amount,
        description = if (it.prisonerPostingType == PostingType.DR) "Payment" else "Reversal payment",
        createdBy = it.createdBy,
        location = advanceRecord.prisonID,
        postingType = it.prisonerPostingType
      )
    }

    var allRepayments = advanceRepaymentsAsResponse + advanceWriteOffsAsResponse

    allRepayments = allRepayments.sortedWith(
      compareByDescending<AdvancePrisonerRepaymentResponse> { it.createdAt }
        .thenByDescending { it.id },
    )

    if (allRepayments.isNotEmpty()) {
      val firstRepayment = allRepayments.lastOrNull()
      if (firstRepayment != null && firstRepayment.postingType == PostingType.CR && firstRepayment.amount == advanceRecord.amount) {
        firstRepayment.description = "Advance credit"
      }
    }

    allRepayments = allRepayments.drop(pageSize * (pageNumber-1)).take(pageSize)

    val pageable = PageRequest.of(pageNumber-1, pageSize)
    val page: Page<AdvancePrisonerRepaymentResponse> = PageImpl(
      allRepayments, pageable, allRepayments.size.toLong()
    )

    return page.toPageResponse { content -> content.map { it } }
  }

  // TODO: remove once refactor is complete
  fun getPrisonerRepaymentsLegacy(advanceId: UUID, pageNumber: Int, pageSize: Int): PagedResponse<AdvancePrisonerRepaymentResponse> {
    val zeroIndexedPage: Int = pageNumber - 1
    val pagedRequest = PageRequest.of(
      zeroIndexedPage,
      pageSize,
      AdvancePaymentsAndWriteOffRepository.prisonerRepaymentsSort,
    )

    val advance = advanceRecordRepository.getAdvanceRecordEntityById(advanceId)
    if (advance == null) {
      throw CustomException("No record found for id $advanceId", HttpStatus.NOT_FOUND)
    }

    return advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceId, pagedRequest).toPageResponse { content ->
      content.map { it }
    }
  }

  @Transactional(rollbackFor = [Exception::class, Error::class])
  fun migrateAdvance(migrationRequest: AdvanceMigrationRequest): AdvanceRecordResponse {
    if (migrationRequest.status != AdvanceStatus.ACTIVE) {
      throw CustomException("Cannot migrate an advance record that is not active", HttpStatus.BAD_REQUEST)
    }

    val existingAdvanceRecord = advanceRecordRepository.getAdvanceRecordByLegacyPaymentProfileId(migrationRequest.legacyPaymentProfileId)
    if (existingAdvanceRecord != null) {
      return AdvanceRecordResponse.fromEntity(existingAdvanceRecord)
    }

    val advanceEntity = migrationRequest.toAdvanceRecordEntity()
    advanceRecordRepository.save(advanceEntity)

    val migrationEntity = migrationRequest.toAdvanceBalanceMigrationEntity(advanceEntity)
    migrationBalanceRepository.save(migrationEntity)

    return AdvanceRecordResponse.fromEntity(advanceEntity)
  }

  fun mergeAdvances(removedPrisonNumber: String, survivedPrisonNumber: String) {
    val updatedRecords = advanceRecordRepository.findByPrisonNumber(removedPrisonNumber)
      .onEach { advanceRecord ->
        advanceRecord.prisonNumber = survivedPrisonNumber
        advanceRecord.updatedBy = "DPS-Merge-Event"
      }
    advanceRecordRepository.saveAll(updatedRecords)
  }

  fun updateAdvance(advanceId: UUID, updateRequest: AdvanceUpdateRequest): AdvanceRecordResponse {
    val existingAdvance = advanceRecordRepository.getAdvanceRecordEntityById(advanceId) ?: throw CustomException("No record found with id $advanceId", HttpStatus.NOT_FOUND)

    existingAdvance.updatedBy = updateRequest.updatedBy
    existingAdvance.comment = updateRequest.comment

    val updatedAdvance = advanceRecordRepository.save(existingAdvance)

    return AdvanceRecordResponse.fromEntity(updatedAdvance)
  }
}
