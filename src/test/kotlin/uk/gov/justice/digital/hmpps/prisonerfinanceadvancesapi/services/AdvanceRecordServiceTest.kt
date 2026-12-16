package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.services

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.Mock
import org.mockito.Mockito.lenient
import org.mockito.Mockito.verify
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.KArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.whenever
import org.mockito.stubbing.Answer
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.clients.GeneralLedgerApiClient
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.exceptions.CustomException
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.PostingType
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceBalanceMigrationEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvancePaymentEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceRecordEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceWriteOffEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvancePaymentType
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.generalledger.CreatePostingRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.generalledger.CreateTransactionRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceMigrationRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceUpdateRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceWriteOffRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRecordRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRepaymentRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRecordResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRepaymentResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvancePaymentRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceRecordRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceWriteOffRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.MigrationBalanceRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class AdvanceRecordServiceTest {
  @Mock
  lateinit var advanceRecordRepository: AdvanceRecordRepository

  @Mock
  lateinit var migrationBalanceRepository: MigrationBalanceRepository

  @Mock
  lateinit var advancePaymentRepository: AdvancePaymentRepository

  @Mock
  lateinit var advanceWriteOffRepository: AdvanceWriteOffRepository

  @Mock
  lateinit var generalLedgerApiClient: GeneralLedgerApiClient

  @Mock
  lateinit var accountResolver: GeneralLedgerAccountResolver

  private lateinit var advanceRecordService: RecordService

  fun clearDb() {
    migrationBalanceRepository.deleteAll()
    advancePaymentRepository.deleteAll()
    advanceWriteOffRepository.deleteAll()
    advanceRecordRepository.deleteAll()
  }

  @BeforeEach
  fun setUp() {
    clearDb()

    advanceRecordService = RecordService(
      advanceRecordRepository = advanceRecordRepository,
      advancePaymentRepository = advancePaymentRepository,
      insertService = InsertService(advanceRecordRepository, advancePaymentRepository),
      generalLedgerApiClient = generalLedgerApiClient,
      accountResolver = accountResolver,
      advanceWriteOffRepository = advanceWriteOffRepository,
      migrationBalanceRepository = migrationBalanceRepository,
    )
  }

  val prisonID = "LEI"
  val prisonNumber = "A123DX"
  val advanceAmount = 10000L
  val advanceId = UUID.randomUUID()
  val advanceEntityTime = Instant.now()
  val advanceEntity = AdvanceRecordEntity(
    id = advanceId,
    legacyPaymentProfileId = 123,
    legacyInformationNumber = "12323",
    prisonNumber = prisonNumber,
    prisonID = prisonID,
    amount = advanceAmount,
    createdOn = advanceEntityTime,
    repaymentStartDate = advanceEntityTime,
    repaymentAmount = 11,
    reference = "test",
    comment = "test",
    createdBy = "TEST",
    status = AdvanceStatus.ACTIVE,
    updatedAt = null,
  )

  @Nested
  inner class CreateAdvanceRecord {
    lateinit var advanceRecordResponse: AdvanceRecordResponse
    val idempotencyKey: UUID = UUID.randomUUID()
    val request = CreateAdvanceRecordRequest(
      legacyPaymentProfileId = 1,
      legacyInformationNumber = "123456",
      prisonNumber = "A123XZ",
      prisonID = "LEI",
      amount = 100,
      createdOn = Instant.now(),
      repaymentStartDate = Instant.now(),
      repaymentAmount = 100,
      reference = "",
      comment = "",
      createdBy = "TEST",
      status = AdvanceStatus.ACTIVE,
      legacyTransactionId = 1234,
    )
    val glTransactionId = UUID.randomUUID()
    val advanceEntity = AdvanceRecordEntity(
      legacyPaymentProfileId = request.legacyPaymentProfileId,
      legacyInformationNumber = request.legacyInformationNumber,
      prisonNumber = request.prisonNumber,
      prisonID = request.prisonID,
      amount = request.amount,
      createdOn = request.createdOn,
      repaymentStartDate = request.repaymentStartDate,
      repaymentAmount = request.repaymentAmount,
      reference = request.reference,
      comment = request.comment,
      createdBy = request.createdBy,
      status = request.status,
      updatedAt = null,
    )

    val advancePaymentEntity = AdvancePaymentEntity(
      advanceRecord = advanceEntity,
      transactionId = glTransactionId,
      prisonerPostingType = PostingType.CR,
      amount = request.amount,
      timestamp = request.createdOn,
      createdBy = request.createdBy,
      idempotencyKey = idempotencyKey,
      paymentType = AdvancePaymentType.INITIAL_PAYMENT,
    )

    @Nested
    inner class AdvanceRecordCreated {
      val prisonSubAccount = UUID.randomUUID()
      val prisonerSubAccount = UUID.randomUUID()

      val glTransactionRequestCaptor = argumentCaptor<CreateTransactionRequest>()
      val paymentEntityCaptor = argumentCaptor<AdvancePaymentEntity>()

      @BeforeEach
      fun setup() {
        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(request.prisonID),
            subRef = eq("1502:ADV"),
          )
        }.thenReturn(prisonSubAccount)

        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(request.prisonNumber),
            subRef = eq("SPENDS"),
          )
        }.thenReturn(prisonerSubAccount)

        whenever(
          generalLedgerApiClient.postTransaction(
            request = glTransactionRequestCaptor.capture(),
            idempotencyKey = eq(idempotencyKey),
          ),
        ).thenReturn(glTransactionId)

        val advanceEntity = AdvanceRecordEntity(
          legacyPaymentProfileId = request.legacyPaymentProfileId,
          legacyInformationNumber = request.legacyInformationNumber,
          prisonNumber = request.prisonNumber,
          prisonID = request.prisonID,
          amount = request.amount,
          createdOn = request.createdOn,
          repaymentStartDate = request.repaymentStartDate,
          repaymentAmount = request.repaymentAmount,
          reference = request.reference,
          comment = request.comment,
          createdBy = request.createdBy,
          status = request.status,
          updatedAt = null,
        )

        whenever(
          advanceRecordRepository.saveAndFlush(any<AdvanceRecordEntity>()),
        ).thenReturn(advanceEntity)

        whenever(
          advancePaymentRepository.saveAndFlush(paymentEntityCaptor.capture()),
        ).thenReturn(advancePaymentEntity)

        advanceRecordResponse = advanceRecordService.createAdvanceRecord(
          createAdvanceRecordRequest = request,
          idempotencyKey = idempotencyKey,
        )
      }

      @Test
      fun `should post transaction to GL`() {
        verify(generalLedgerApiClient, times(1)).postTransaction(
          request = any(),
          idempotencyKey = eq(idempotencyKey),
        )

        val glRequest = glTransactionRequestCaptor.firstValue

        assertThat(glRequest.legacyTransactionId).isEqualTo(request.legacyTransactionId)
        assertThat(glRequest.amount).isEqualTo(request.amount)
        assertThat(glRequest.description).isEqualTo(request.comment)
        assertThat(glRequest.reference).isEqualTo(request.reference)
        assertThat(glRequest.timestamp).isEqualTo(request.createdOn)
        assertThat(glRequest.entrySequence).isEqualTo(1)
        assertThat(glRequest.postings).hasSize(2)

        val debitPosting = glRequest.postings.first { it.type == CreatePostingRequest.Type.DR }
        assertThat(debitPosting.entrySequence).isEqualTo(1)
        assertThat(debitPosting.amount).isEqualTo(request.amount)
        assertThat(debitPosting.subAccountId).isEqualTo(prisonSubAccount)

        val creditPosting = glRequest.postings.first { it.type == CreatePostingRequest.Type.CR }
        assertThat(creditPosting.entrySequence).isEqualTo(2)
        assertThat(creditPosting.amount).isEqualTo(request.amount)
        assertThat(creditPosting.subAccountId).isEqualTo(prisonerSubAccount)
      }

      @Test
      fun `should create an advance record`() {
        verify(advanceRecordRepository, times(1))
          .saveAndFlush(any<AdvanceRecordEntity>())

        verify(advancePaymentRepository, times(1))
          .saveAndFlush(any<AdvancePaymentEntity>())

        assertThat(advanceRecordResponse.id).isNotNull()
        assertThat(advanceRecordResponse.createdOn).isEqualTo(request.createdOn)
        assertThat(advanceRecordResponse.createdBy).isEqualTo(request.createdBy)
        assertThat(advanceRecordResponse.reference).isEqualTo(request.reference)
        assertThat(advanceRecordResponse.prisonNumber).isEqualTo(request.prisonNumber)
        assertThat(advanceRecordResponse.amount).isEqualTo(request.amount)
        assertThat(advanceRecordResponse.status).isEqualTo(request.status)
        assertThat(advanceRecordResponse.comment).isEqualTo(request.comment)
        assertThat(advanceRecordResponse.legacyInformationNumber).isEqualTo(request.legacyInformationNumber)
        assertThat(advanceRecordResponse.legacyPaymentProfileId).isEqualTo(request.legacyPaymentProfileId)
        assertThat(advanceRecordResponse.repaymentAmount).isEqualTo(request.repaymentAmount)
        assertThat(advanceRecordResponse.repaymentStartDate).isEqualTo(request.repaymentStartDate)

        val paymentEntitySaved = paymentEntityCaptor.firstValue
        assertThat(paymentEntitySaved.amount).isEqualTo(request.amount)
        assertThat(paymentEntitySaved.prisonerPostingType).isEqualTo(PostingType.CR)
        assertThat(paymentEntitySaved.paymentType).isEqualTo(AdvancePaymentType.INITIAL_PAYMENT)
      }
    }

    @Nested
    inner class AdvanceRecordRepositoryThrowsDataIntegrityViolationException {
      val advanceEntity = AdvanceRecordEntity(
        legacyPaymentProfileId = request.legacyPaymentProfileId,
        legacyInformationNumber = request.legacyInformationNumber,
        prisonNumber = request.prisonNumber,
        prisonID = request.prisonID,
        amount = request.amount,
        createdOn = request.createdOn,
        repaymentStartDate = request.repaymentStartDate,
        repaymentAmount = request.repaymentAmount,
        reference = request.reference,
        comment = request.comment,
        createdBy = request.createdBy,
        status = request.status,
        updatedAt = null,
      )

      @BeforeEach
      fun setup() {
        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(request.prisonID),
            subRef = eq("1502:ADV"),
          )
        }.thenReturn(UUID.randomUUID())

        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(request.prisonNumber),
            subRef = eq("SPENDS"),
          )
        }.thenReturn(UUID.randomUUID())

        whenever(
          generalLedgerApiClient.postTransaction(
            request = any<CreateTransactionRequest>(),
            idempotencyKey = eq(idempotencyKey),
          ),
        ).thenReturn(glTransactionId)

        whenever {
          advanceRecordRepository.saveAndFlush(any<AdvanceRecordEntity>())
        }.thenThrow(DataIntegrityViolationException("uc_advance_records_legacy_payment_profile_id"))

        whenever {
          advanceRecordRepository.getAdvanceRecordByLegacyPaymentProfileId(
            legacyPaymentProfileId = request.legacyPaymentProfileId,
          )
        }.thenReturn(advanceEntity)

        whenever {
          advancePaymentRepository.findByTransactionId(transactionId = glTransactionId)
        }.thenReturn(advancePaymentEntity)

        advanceRecordResponse = advanceRecordService.createAdvanceRecord(
          createAdvanceRecordRequest = request,
          idempotencyKey = idempotencyKey,
        )
      }

      @Test
      fun `should handle data integrity violation exception and return existing record`() {
        verify(advanceRecordRepository, times(1))
          .saveAndFlush(any<AdvanceRecordEntity>())

        verify(advanceRecordRepository, times(1))
          .getAdvanceRecordByLegacyPaymentProfileId(request.legacyPaymentProfileId)

        assertThat(advanceRecordResponse.id).isEqualTo(advanceEntity.id)
        assertThat(advanceRecordResponse.createdOn).isEqualTo(request.createdOn)
        assertThat(advanceRecordResponse.createdBy).isEqualTo(request.createdBy)
        assertThat(advanceRecordResponse.reference).isEqualTo(request.reference)
        assertThat(advanceRecordResponse.prisonNumber).isEqualTo(request.prisonNumber)
        assertThat(advanceRecordResponse.amount).isEqualTo(request.amount)
        assertThat(advanceRecordResponse.status).isEqualTo(request.status)
        assertThat(advanceRecordResponse.comment).isEqualTo(request.comment)
        assertThat(advanceRecordResponse.legacyInformationNumber).isEqualTo(request.legacyInformationNumber)
        assertThat(advanceRecordResponse.legacyPaymentProfileId).isEqualTo(request.legacyPaymentProfileId)
        assertThat(advanceRecordResponse.repaymentAmount).isEqualTo(request.repaymentAmount)
        assertThat(advanceRecordResponse.repaymentStartDate).isEqualTo(request.repaymentStartDate)
      }
    }

    @Nested
    inner class AdvancePaymentRepositoryThrowsDataIntegrityViolationException {
      @BeforeEach
      fun setup() {
        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(request.prisonID),
            subRef = eq("1502:ADV"),
          )
        }.thenReturn(UUID.randomUUID())

        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(request.prisonNumber),
            subRef = eq("SPENDS"),
          )
        }.thenReturn(UUID.randomUUID())

        whenever(
          generalLedgerApiClient.postTransaction(
            request = any<CreateTransactionRequest>(),
            idempotencyKey = eq(idempotencyKey),
          ),
        ).thenReturn(glTransactionId)

        whenever {
          advanceRecordRepository.saveAndFlush(any<AdvanceRecordEntity>())
        }.thenReturn(advanceEntity)

        whenever {
          advanceRecordRepository.getAdvanceRecordByLegacyPaymentProfileId(request.legacyPaymentProfileId)
        }.thenReturn(advanceEntity)

        whenever {
          advancePaymentRepository.saveAndFlush(any<AdvancePaymentEntity>())
        }.thenThrow(DataIntegrityViolationException("uc_advance_record_payments_transaction_id"))

        whenever(
          advancePaymentRepository.findByTransactionId(
            transactionId = glTransactionId,
          ),
        ).thenReturn(advancePaymentEntity)

        advanceRecordResponse = advanceRecordService.createAdvanceRecord(
          createAdvanceRecordRequest = request,
          idempotencyKey = idempotencyKey,
        )
      }

      @Test
      fun `should handle data integrity violation exception and return existing record`() {
        verify(advanceRecordRepository, times(1))
          .saveAndFlush(any<AdvanceRecordEntity>())

        verify(advancePaymentRepository, times(1))
          .saveAndFlush(any<AdvancePaymentEntity>())

        verify(advancePaymentRepository, times(1))
          .findByTransactionId(eq(glTransactionId))

        assertThat(advanceRecordResponse.id).isEqualTo(advanceEntity.id)
        assertThat(advanceRecordResponse.createdOn).isEqualTo(request.createdOn)
        assertThat(advanceRecordResponse.createdBy).isEqualTo(request.createdBy)
        assertThat(advanceRecordResponse.reference).isEqualTo(request.reference)
        assertThat(advanceRecordResponse.prisonNumber).isEqualTo(request.prisonNumber)
        assertThat(advanceRecordResponse.amount).isEqualTo(request.amount)
        assertThat(advanceRecordResponse.status).isEqualTo(request.status)
        assertThat(advanceRecordResponse.comment).isEqualTo(request.comment)
        assertThat(advanceRecordResponse.legacyInformationNumber).isEqualTo(request.legacyInformationNumber)
        assertThat(advanceRecordResponse.legacyPaymentProfileId).isEqualTo(request.legacyPaymentProfileId)
        assertThat(advanceRecordResponse.repaymentAmount).isEqualTo(request.repaymentAmount)
        assertThat(advanceRecordResponse.repaymentStartDate).isEqualTo(request.repaymentStartDate)
      }
    }
  }

  @Nested
  inner class RepayAdvance {

    val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
      amount = 11,
      legacyTransactionId = 123,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    val advancePaymentRefundRequest = CreateAdvanceRepaymentRequest(
      amount = 11,
      legacyTransactionId = 123,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
      isReversal = true,
    )

    val prisonID = "LEI"
    val prisonNumber = "A123DX"
    val advanceAmount = 10000L
    val advanceId = UUID.randomUUID()
    val idempotencyKey = UUID.randomUUID()
    val transactionToGl = argumentCaptor<CreateTransactionRequest>()
    val savedPaymentEntity = argumentCaptor<AdvancePaymentEntity>()
    val savedAdvanceEntity = argumentCaptor<AdvanceRecordEntity>()

    val glTransactionId = UUID.randomUUID()
    val prisonSubAccount = UUID.randomUUID()
    val prisonerSubAccount = UUID.randomUUID()

    lateinit var advanceRepaymentResponse: AdvanceRepaymentResponse

    val advanceEntityTime = Instant.now()
    val advanceEntity = AdvanceRecordEntity(
      id = advanceId,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "12323",
      prisonNumber = prisonNumber,
      prisonID = prisonID,
      amount = advanceAmount,
      createdOn = advanceEntityTime,
      repaymentStartDate = advanceEntityTime,
      repaymentAmount = 11,
      reference = "test",
      comment = "test",
      createdBy = "TEST",
      status = AdvanceStatus.ACTIVE,
      updatedAt = null,
    )

    val advancePaymentToPrisonerEntity = AdvancePaymentEntity(
      advanceRecord = advanceEntity,
      transactionId = UUID.randomUUID(),
      prisonerPostingType = PostingType.CR,
      amount = advanceAmount,
      timestamp = Instant.now(),
      createdBy = "TEST",
      idempotencyKey = UUID.randomUUID(),
      paymentType = AdvancePaymentType.INITIAL_PAYMENT,
    )

    @Nested
    inner class SuccessfulCases {

      @BeforeEach
      fun setup() {
        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(prisonID),
            subRef = eq("1502:ADV"),
          )
        }.thenReturn(prisonSubAccount)

        whenever {
          accountResolver.resolveSubAccount(
            parentRef = eq(prisonNumber),
            subRef = eq("SPENDS"),
          )
        }.thenReturn(prisonerSubAccount)

        whenever {
          generalLedgerApiClient.postTransaction(
            request = transactionToGl.capture(),
            idempotencyKey = eq(idempotencyKey),
          )
        }.thenReturn(glTransactionId)

        whenever(
          advancePaymentRepository.saveAndFlush(savedPaymentEntity.capture()),
        ).thenAnswer { it.arguments[0] }

        whenever(
          advanceRecordRepository.saveAndFlush(savedAdvanceEntity.capture()),
        ).thenAnswer { it.arguments[0] }
      }

      @Test
      fun `should create a transaction in GL for the advance repayment`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )
        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity))

        advanceRepaymentResponse = advanceRecordService.repayAdvance(
          advanceRepaymentRequest,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )

        val glRequest = transactionToGl.firstValue

        assertThat(glRequest.reference).isEqualTo("")
        assertThat(glRequest.amount).isEqualTo(advanceRepaymentRequest.amount)
        assertThat(glRequest.entrySequence).isEqualTo(2)
        assertThat(glRequest.legacyTransactionId).isEqualTo(advanceRepaymentRequest.legacyTransactionId)
        assertThat(glRequest.timestamp).isEqualTo(advanceRepaymentRequest.createdAt)
        assertThat(glRequest.description).isEqualTo(advanceRepaymentRequest.description)
        assertThat(glRequest.postings).hasSize(2)

        val debitPosting = glRequest.postings.first { it.type == CreatePostingRequest.Type.DR }
        assertThat(debitPosting.entrySequence).isEqualTo(1)
        assertThat(debitPosting.amount).isEqualTo(advanceRepaymentRequest.amount)
        assertThat(debitPosting.subAccountId).isEqualTo(prisonerSubAccount)

        val creditPosting = glRequest.postings.first { it.type == CreatePostingRequest.Type.CR }
        assertThat(creditPosting.entrySequence).isEqualTo(2)
        assertThat(creditPosting.amount).isEqualTo(advanceRepaymentRequest.amount)
        assertThat(creditPosting.subAccountId).isEqualTo(prisonSubAccount)
      }

      @Test
      fun `should save the advance repayment to the repository`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )
        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity))

        advanceRepaymentResponse = advanceRecordService.repayAdvance(
          advanceRepaymentRequest,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )
        val savedAdvanceRepayment = savedPaymentEntity.firstValue
        verify(
          advancePaymentRepository,
          times(1),
        ).saveAndFlush(any<AdvancePaymentEntity>())

        assertThat(advanceRepaymentResponse.id).isEqualTo(savedAdvanceRepayment.id)
        assertThat(savedAdvanceRepayment.prisonerPostingType).isEqualTo(PostingType.DR)
        assertThat(savedAdvanceRepayment.paymentType).isEqualTo(AdvancePaymentType.REPAYMENT)

        assertThat(advanceRepaymentResponse.advanceId).isEqualTo(advanceId)
        assertThat(advanceRepaymentResponse.legacyTransactionId).isEqualTo(advanceRepaymentRequest.legacyTransactionId)
        assertThat(advanceRepaymentResponse.amount).isEqualTo(advanceRepaymentRequest.amount)
        assertThat(advanceRepaymentResponse.createdAt).isEqualTo(advanceRepaymentRequest.createdAt)
        assertThat(advanceRepaymentResponse.createdBy).isEqualTo(advanceRepaymentRequest.createdBy)
        assertThat(advanceRepaymentResponse.transactionId).isEqualTo(glTransactionId)
      }

      @Test
      fun `should save the advance refund payment to the repository`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )

        val payment = AdvancePaymentEntity(
          advanceRecord = advanceEntity,
          transactionId = UUID.randomUUID(),
          prisonerPostingType = PostingType.DR,
          paymentType = AdvancePaymentType.REPAYMENT,
          amount = 11,
          timestamp = Instant.now(),
          createdBy = "TEST",
          idempotencyKey = UUID.randomUUID(),
        )

        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity, payment))

        advanceRepaymentResponse = advanceRecordService.repayAdvance(
          repaymentRequest = advancePaymentRefundRequest,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )
        val savedAdvanceRepayment = savedPaymentEntity.firstValue
        verify(
          advancePaymentRepository,
          times(1),
        ).saveAndFlush(any<AdvancePaymentEntity>())

        assertThat(advanceRepaymentResponse.id).isEqualTo(savedAdvanceRepayment.id)
        assertThat(savedAdvanceRepayment.prisonerPostingType).isEqualTo(PostingType.CR)
        assertThat(savedAdvanceRepayment.paymentType).isEqualTo(AdvancePaymentType.REVERSAL_PAYMENT)

        assertThat(advanceRepaymentResponse.advanceId).isEqualTo(advanceId)
        assertThat(advanceRepaymentResponse.legacyTransactionId).isEqualTo(advancePaymentRefundRequest.legacyTransactionId)
        assertThat(advanceRepaymentResponse.amount).isEqualTo(advancePaymentRefundRequest.amount)
        assertThat(advanceRepaymentResponse.createdAt).isEqualTo(advancePaymentRefundRequest.createdAt)
        assertThat(advanceRepaymentResponse.createdBy).isEqualTo(advancePaymentRefundRequest.createdBy)
        assertThat(advanceRepaymentResponse.transactionId).isEqualTo(glTransactionId)
      }

      @Test
      fun `should update the advance status when a repayment zeros the balance (paid off)`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )
        val advanceRepayment = AdvancePaymentEntity(
          advanceRecord = advanceEntity,
          transactionId = UUID.randomUUID(),
          prisonerPostingType = PostingType.DR,
          amount = advanceAmount / 2,
          timestamp = Instant.now(),
          createdBy = "TEST",
          idempotencyKey = UUID.randomUUID(),
          paymentType = AdvancePaymentType.REPAYMENT,
        )

        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity, advanceRepayment))

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = advanceAmount / 2,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 2,
        )

        advanceRepaymentResponse = advanceRecordService.repayAdvance(
          advanceRepaymentRequest,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )

        verify(
          advancePaymentRepository,
          times(1),
        ).findAdvancePaymentEntitiesByAdvanceRecordId(advanceId)

        verify(advanceRecordRepository, times(1)).saveAndFlush(any<AdvanceRecordEntity>())

        val updatedAdvance = savedAdvanceEntity.firstValue

        assertThat(updatedAdvance.id).isEqualTo(advanceId)
        assertThat(updatedAdvance.status).isEqualTo(AdvanceStatus.REPAID)
        assertThat(updatedAdvance.updatedAt).isNotNull()
      }

      @Test
      fun `should update the advance status to active when refunding of paid off advance`() {
        val inactiveAdvanceEntity = advanceEntity.copy(status = AdvanceStatus.REPAID, id = UUID.randomUUID())

        whenever { advanceRecordRepository.getAdvanceRecordEntityById(inactiveAdvanceEntity.id) }.thenReturn(
          inactiveAdvanceEntity,
        )

        val advanceRepayment = AdvancePaymentEntity(
          advanceRecord = inactiveAdvanceEntity,
          transactionId = UUID.randomUUID(),
          prisonerPostingType = PostingType.DR,
          amount = advanceAmount,
          timestamp = Instant.now(),
          createdBy = "TEST",
          idempotencyKey = idempotencyKey,
          paymentType = AdvancePaymentType.REPAYMENT,
        )

        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(inactiveAdvanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity, advanceRepayment))

        val advanceRefundRequest = CreateAdvanceRepaymentRequest(
          amount = advanceAmount,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 1,
          isReversal = true,
        )

        advanceRepaymentResponse = advanceRecordService.repayAdvance(
          advanceRefundRequest,
          advanceId = inactiveAdvanceEntity.id,
          idempotencyKey = idempotencyKey,
        )

        verify(
          advancePaymentRepository,
          times(1),
        ).findAdvancePaymentEntitiesByAdvanceRecordId(inactiveAdvanceEntity.id)

        verify(advanceRecordRepository, times(1)).saveAndFlush(any<AdvanceRecordEntity>())

        val updatedAdvance = savedAdvanceEntity.firstValue

        assertThat(updatedAdvance.id).isEqualTo(inactiveAdvanceEntity.id)
        assertThat(updatedAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)
        assertThat(updatedAdvance.updatedAt).isNotNull()
      }

      @Test
      fun `Should refund a written off advance and change its status back to active`() {
        val writtenOffAdvanceEntity = advanceEntity.copy(status = AdvanceStatus.WRITTEN_OFF, id = UUID.randomUUID())

        whenever { advanceRecordRepository.getAdvanceRecordEntityById(writtenOffAdvanceEntity.id) }.thenReturn(
          writtenOffAdvanceEntity,
        )

        val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
          advanceRecord = writtenOffAdvanceEntity,
          transactionId = UUID.randomUUID(),
          prisonerPostingType = PostingType.CR,
          amount = writtenOffAdvanceEntity.amount,
          timestamp = Instant.now(),
          createdBy = "TEST",
          idempotencyKey = UUID.randomUUID(),
          paymentType = AdvancePaymentType.INITIAL_PAYMENT,
        )

        val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
          advanceRecord = writtenOffAdvanceEntity,
          transactionId = UUID.randomUUID(),
          prisonerPostingType = PostingType.DR,
          amount = 2000,
          timestamp = Instant.now(),
          createdBy = "TEST",
          idempotencyKey = UUID.randomUUID(),
          paymentType = AdvancePaymentType.REPAYMENT,
        )

        val advanceWriteOff = AdvanceWriteOffEntity(
          advanceRecordId = writtenOffAdvanceEntity.id,
          amount = 8000L,
          createdBy = "TEST",
          createdAt = Instant.now(),
          writeOffAccountPostingType = PostingType.DR,
          idempotencyKey = UUID.randomUUID(),
        )

        whenever(advanceWriteOffRepository.findByAdvanceRecordId(writtenOffAdvanceEntity.id)).thenReturn(
          listOf(
            advanceWriteOff,
          ),
        )

        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(writtenOffAdvanceEntity.id),
        ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne))

        val advancePaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 2000,
          legacyTransactionId = 12345,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "advance repayment",
          entrySequence = 1,
          isReversal = true,
        )

        advanceRecordService.repayAdvance(
          repaymentRequest = advancePaymentRequest,
          advanceId = writtenOffAdvanceEntity.id,
          idempotencyKey = idempotencyKey,
        )

        verify(
          advancePaymentRepository,
          times(1),
        ).findAdvancePaymentEntitiesByAdvanceRecordId(writtenOffAdvanceEntity.id)

        verify(advanceRecordRepository, times(1)).saveAndFlush(any<AdvanceRecordEntity>())

        val updatedAdvance = savedAdvanceEntity.firstValue

        assertThat(updatedAdvance.id).isEqualTo(writtenOffAdvanceEntity.id)
        assertThat(updatedAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)
        assertThat(updatedAdvance.updatedAt).isNotNull()
      }

      @Test
      fun `should not update the advance when a repayment does not zero the balance`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )
        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity))

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 1,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 2,
        )

        advanceRepaymentResponse = advanceRecordService.repayAdvance(
          advanceRepaymentRequest,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )

        verify(
          advancePaymentRepository,
          times(1),
        ).findAdvancePaymentEntitiesByAdvanceRecordId(advanceId)

        verify(advanceRecordRepository, times(1)).saveAndFlush(any<AdvanceRecordEntity>())

        val updatedAdvance = savedAdvanceEntity.firstValue

        assertThat(updatedAdvance.id).isEqualTo(advanceId)
        assertThat(updatedAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)
        assertThat(updatedAdvance.updatedAt).isNull()
      }

      @Test
      fun `should return the transaction without throwing if it already exists in the mapping table`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )
        val legacyTransactionId = 123L

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 1,
          legacyTransactionId = legacyTransactionId,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 2,
        )

        val glUUID = UUID.randomUUID()

        val advancePaymentEntity = AdvancePaymentEntity(
          id = UUID.randomUUID(),
          advanceRecord = advanceEntity,
          transactionId = glUUID,
          prisonerPostingType = PostingType.DR,
          amount = advanceRepaymentRequest.amount,
          timestamp = advanceRepaymentRequest.createdAt,
          createdBy = advanceRepaymentRequest.createdBy,
          idempotencyKey = UUID.randomUUID(),
          paymentType = AdvancePaymentType.REPAYMENT,
        )

        whenever(advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId))
          .thenReturn(listOf(advancePaymentToPrisonerEntity))

        whenever(
          advanceRecordService.postAdvanceRepaymentTransaction(
            advanceRepaymentRequest,
            prisonID,
            prisonNumber,
            idempotencyKey,
          ),
        ).thenAnswer(Answer { glUUID })

        whenever(advanceRecordRepository.saveAndFlush(savedAdvanceEntity.capture()))
          .thenAnswer { it.arguments[0] }

        whenever(
          advancePaymentRepository.saveAndFlush<AdvancePaymentEntity>(
            argThat { this.transactionId == glUUID },
          ),
        )
          .thenThrow(DataIntegrityViolationException("uc_advance_record_payments_transaction_id"))

        whenever(advancePaymentRepository.findByTransactionId(glUUID)).thenReturn(advancePaymentEntity)

        assertDoesNotThrow {
          advanceRecordService.repayAdvance(
            advanceRepaymentRequest,
            advanceId = advanceId,
            idempotencyKey = idempotencyKey,
          )
        }

        val savedRepayment = advanceRecordService.repayAdvance(
          advanceRepaymentRequest,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )

        assertThat(savedRepayment.transactionId).isEqualTo(glUUID)
      }
    }

    @Nested
    inner class RepayAdvanceErrors {
      @Test
      fun `should throw a bad request exception when the repayment is greater than the outstanding balance`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )

        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity))

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 999999999,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 2,
        )

        val exception = assertThrows<CustomException> {
          advanceRecordService.repayAdvance(
            advanceRepaymentRequest,
            advanceId = advanceId,
            idempotencyKey = idempotencyKey,
          )
        }

        assertThat(exception.status).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(exception.message).isEqualTo("Repayments cannot exceed the balance of the advance record")
      }

      @Test
      fun `should throw a bad request exception when the refund is greater than the paid balance`() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )

        whenever(
          advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
        ).thenReturn(listOf(advancePaymentToPrisonerEntity))

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 1,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          isReversal = true,
          entrySequence = 1,
        )

        val exception = assertThrows<CustomException> {
          advanceRecordService.repayAdvance(
            advanceRepaymentRequest,
            advanceId = advanceId,
            idempotencyKey = idempotencyKey,
          )
        }

        assertThat(exception.status).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(exception.message).contains("Amount outstanding cannot be greater than issued amount")
      }

      @Test
      fun `should throw a bad request exception when the advance has a status of REPAID`() {
        val repaidAdvance = AdvanceRecordEntity(
          legacyPaymentProfileId = 123,
          legacyInformationNumber = "123",
          prisonNumber = "A231HX",
          prisonID = "LEI",
          amount = 123,
          createdOn = Instant.now(),
          repaymentStartDate = Instant.now(),
          repaymentAmount = 1,
          reference = "",
          comment = "",
          createdBy = "TEST",
          updatedAt = null,
          status = AdvanceStatus.REPAID,
        )

        whenever { advanceRecordRepository.getAdvanceRecordEntityById(repaidAdvance.id) }.thenReturn(
          repaidAdvance,
        )

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 11,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 2,
        )

        val exception = assertThrows<CustomException> {
          advanceRecordService.repayAdvance(
            advanceRepaymentRequest,
            advanceId = repaidAdvance.id,
            idempotencyKey = idempotencyKey,
          )
        }

        assertThat(exception.status).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(exception.message).isEqualTo("Cannot repay an advance with the status of REPAID")
      }

      @Test
      fun `should throw a bad request exception when the advance has a status of WRITTEN_OFF`() {
        val repaidAdvance = AdvanceRecordEntity(
          legacyPaymentProfileId = 123,
          legacyInformationNumber = "123",
          prisonNumber = "A231HX",
          prisonID = "LEI",
          amount = 123,
          createdOn = Instant.now(),
          repaymentStartDate = Instant.now(),
          repaymentAmount = 1,
          reference = "",
          comment = "",
          createdBy = "TEST",
          updatedAt = null,
          status = AdvanceStatus.WRITTEN_OFF,
        )

        whenever { advanceRecordRepository.getAdvanceRecordEntityById(repaidAdvance.id) }.thenReturn(
          repaidAdvance,
        )

        val advanceRepaymentRequest = CreateAdvanceRepaymentRequest(
          amount = 11,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "Test description",
          entrySequence = 2,
        )

        val exception = assertThrows<CustomException> {
          advanceRecordService.repayAdvance(
            advanceRepaymentRequest,
            advanceId = repaidAdvance.id,
            idempotencyKey = idempotencyKey,
          )
        }

        assertThat(exception.status).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(exception.message).isEqualTo("Cannot repay an advance with the status of WRITTEN_OFF")
      }
    }

    @Nested
    inner class IdempotencyCase {
      @Test
      fun `Should find existing advance payment record and return it rather than creating a new one`() {
        val advancePaymentEntity = AdvancePaymentEntity(
          advanceRecord = advanceEntity,
          transactionId = UUID.randomUUID(),
          prisonerPostingType = PostingType.DR,
          amount = advanceEntity.amount,
          timestamp = Instant.now(),
          createdBy = "TEST",
          idempotencyKey = idempotencyKey,
          paymentType = AdvancePaymentType.REPAYMENT,
        )

        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id) }.thenReturn(advanceEntity)
        whenever { advancePaymentRepository.findByIdempotencyKey(idempotencyKey) }.thenReturn(
          advancePaymentEntity,
        )

        val request = CreateAdvanceRepaymentRequest(
          amount = advanceEntity.amount,
          legacyTransactionId = 123,
          createdAt = Instant.now(),
          createdBy = "TEST",
          description = "",
          entrySequence = 1,
          isReversal = false,
        )
        val response = advanceRecordService.repayAdvance(
          repaymentRequest = request,
          advanceId = advanceId,
          idempotencyKey = idempotencyKey,
        )

        assertThat(response.id).isEqualTo(advancePaymentEntity.id)
        assertThat(response.legacyTransactionId).isEqualTo(request.legacyTransactionId)
        assertThat(response.description).isEqualTo(request.description)
        assertThat(response.entrySequence).isEqualTo(request.entrySequence)

        verify(
          generalLedgerApiClient,
          never(),
        ).postTransaction(any(), any())
        verify(
          advancePaymentRepository,
          never(),
        ).save(any())
        verify(
          advanceRecordRepository,
          never(),
        ).save(any())
      }
    }
  }

  @Nested
  inner class CalculateAdvanceBalance {
    val idempotencyKey = UUID.randomUUID()
    val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
      advanceRecord = advanceEntity,
      transactionId = UUID.randomUUID(),
      prisonerPostingType = PostingType.CR,
      amount = advanceEntity.amount,
      timestamp = Instant.now(),
      createdBy = "TEST",
      idempotencyKey = idempotencyKey,
      paymentType = AdvancePaymentType.INITIAL_PAYMENT,
    )

    val today: Instant = Instant.now()
    val yesterday: Instant = Instant.now().minus(1, ChronoUnit.DAYS)

    @Test
    fun `should calculate the advance balance when the advance doesn't have any repayments`() {
      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(advancePaymentCreditToPrisoner.amount)
    }

    @Test
    fun `should calculate the advance balance when the advance has some repayments`() {
      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 100,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val advancePaymentDebitToPrisonerTwo = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 100,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne, advancePaymentDebitToPrisonerTwo))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(9800)
    }

    @Test
    fun `should calculate the advance balance when the advance is paid off`() {
      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 5000,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val advancePaymentDebitToPrisonerTwo = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 5000,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne, advancePaymentDebitToPrisonerTwo))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(0)
    }

    @Test
    fun `should calculate the advance balance where there are write-offs`() {
      val writeOffOne = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 2000,
        createdBy = "TEST",
        createdAt = Instant.now(),
        writeOffAccountPostingType = PostingType.DR,
        idempotencyKey = UUID.randomUUID(),
      )

      val writeOffTwo = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 2000,
        createdBy = "TEST",
        createdAt = Instant.now(),
        writeOffAccountPostingType = PostingType.DR,
        idempotencyKey = UUID.randomUUID(),
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(writeOffOne, writeOffTwo))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(6000)
    }

    @Test
    fun `should calculate the advance balance where there are write-offs and repayments`() {
      val advancePaymentDebitToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 500,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val writeOffOne = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 2000,
        createdBy = "TEST",
        createdAt = Instant.now(),
        writeOffAccountPostingType = PostingType.DR,
        idempotencyKey = UUID.randomUUID(),
      )

      val writeOffTwo = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 2000,
        createdBy = "TEST",
        createdAt = Instant.now(),
        writeOffAccountPostingType = PostingType.DR,
        idempotencyKey = UUID.randomUUID(),
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisoner))

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(writeOffOne, writeOffTwo))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(5500)
    }

    @Test
    fun `should calculate balance with a starting migration`() {
      whenever(
        migrationBalanceRepository.findByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(
        AdvanceBalanceMigrationEntity(
          advanceRecord = advanceEntity,
          amountOutstanding = 80L,
          timestamp = today,
        ),
      )

      // when there is a migration, we use a different repo method for payments
      whenever(
        advancePaymentRepository.findByAdvanceRecordIdAndTimestampAfter(advanceEntity.id, today),
      ).thenReturn(emptyList())

      // when there is a migration, we use a different repo method for write-offs
      whenever(
        advanceWriteOffRepository.findByAdvanceRecordIdAndCreatedAtAfter(advanceEntity.id, today),
      ).thenReturn(emptyList())

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(80)
    }

    @Test
    fun `should calculate balance with a repayment after migration`() {
      val advanceRepayment = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        amount = 20L,
        timestamp = today,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        createdBy = "",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        migrationBalanceRepository.findByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(
        AdvanceBalanceMigrationEntity(
          advanceRecord = advanceEntity,
          amountOutstanding = 80L,
          timestamp = yesterday,
        ),
      )
      whenever(
        advancePaymentRepository.findByAdvanceRecordIdAndTimestampAfter(advanceEntity.id, yesterday),
      ).thenReturn(listOf(advanceRepayment))

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordIdAndCreatedAtAfter(advanceEntity.id, yesterday),
      ).thenReturn(emptyList())

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(60)
    }

    @Test
    fun `should calculate balance with a partial write off after migration`() {
      val advanceWriteOff = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 30L,
        createdBy = "",
        createdAt = today,
        writeOffAccountPostingType = PostingType.DR,
        idempotencyKey = UUID.randomUUID(),
      )

      whenever(
        migrationBalanceRepository.findByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(
        AdvanceBalanceMigrationEntity(
          advanceRecord = advanceEntity,
          amountOutstanding = 80L,
          timestamp = yesterday,
        ),
      )
      whenever(
        advancePaymentRepository.findByAdvanceRecordIdAndTimestampAfter(advanceEntity.id, yesterday),
      ).thenReturn(emptyList())

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordIdAndCreatedAtAfter(advanceEntity.id, yesterday),
      ).thenReturn(listOf(advanceWriteOff))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(50)
    }

    @Test
    fun `should calculate the advance balance where there is a repayment and a refund`() {
      val advancePaymentFromPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 1,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val advancePaymentRefundToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = 1,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = idempotencyKey,
        paymentType = AdvancePaymentType.REVERSAL_PAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentFromPrisoner, advancePaymentRefundToPrisoner))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(advanceEntity.amount)
    }

    @Test
    fun `should calculate the advance balance where there is a writeoff and a refund`() {
      val writeOffOne = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 2000,
        createdBy = "TEST",
        createdAt = Instant.now(),
        writeOffAccountPostingType = PostingType.DR,
        idempotencyKey = UUID.randomUUID(),
      )

      val writeOffTwo = AdvanceWriteOffEntity(
        advanceRecordId = advanceEntity.id,
        amount = 1000,
        createdBy = "TEST",
        createdAt = Instant.now(),
        writeOffAccountPostingType = PostingType.CR,
        idempotencyKey = UUID.randomUUID(),
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(writeOffOne, writeOffTwo))

      val accountBalance = advanceRecordService.calculateAdvanceBalance(advanceEntity)

      assertThat(accountBalance).isEqualTo(advanceAmount - 1000L)
    }
  }

  @Nested
  inner class GetAdvanceBalance {

    val advanceDate = LocalDate.parse("20/10/2026", DateTimeFormatter.ofPattern("dd/MM/yyyy")).atStartOfDay(ZoneId.of("Europe/London")).toInstant()
    val expectedNextPaymentDate = LocalDate.parse("27/10/2026", DateTimeFormatter.ofPattern("dd/MM/yyyy"))

    val advanceEntity = AdvanceRecordEntity(
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "123312",
      prisonNumber = "A123XS",
      prisonID = "LEI",
      amount = 100,
      createdOn = advanceDate,
      repaymentStartDate = advanceDate,
      repaymentAmount = 10,
      reference = "",
      comment = "",
      createdBy = "TEST",
      status = AdvanceStatus.ACTIVE,
      updatedAt = null,
    )

    val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
      advanceRecord = advanceEntity,
      transactionId = UUID.randomUUID(),
      prisonerPostingType = PostingType.CR,
      amount = advanceEntity.amount,
      timestamp = Instant.now(),
      createdBy = "TEST",
      idempotencyKey = UUID.randomUUID(),
      paymentType = AdvancePaymentType.INITIAL_PAYMENT,
    )

    @Test
    fun `Should throw 404 exception when advance entity does not exist`() {
      val error = assertThrows<CustomException> {
        advanceRecordService.getAdvanceBalance(UUID.randomUUID())
      }

      assertThat(error.status).isEqualTo(HttpStatus.NOT_FOUND)
    }

    @Test
    fun `Should calculate the balance when an advance is fully repaid`() {
      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 50,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val advancePaymentDebitToPrisonerTwo = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 50,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne, advancePaymentDebitToPrisonerTwo))

      whenever(
        advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id),
      ).thenReturn(advanceEntity)

      val balance = advanceRecordService.getAdvanceBalance(advanceEntity.id)

      assertThat(balance.balanceOutstanding).isEqualTo(0)
      assertThat(balance.advanceAmount).isEqualTo(advanceEntity.amount)
      assertThat(balance.weeklyPaymentAmount).isEqualTo(advanceEntity.repaymentAmount)
      assertThat(balance.remainingPayments).isEqualTo(0)
    }

    @Test
    fun `Should calculate the balance correctly when there is a balance outstanding`() {
      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 50,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val advancePaymentDebitToPrisonerTwo = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 10,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne, advancePaymentDebitToPrisonerTwo))

      whenever(
        advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id),
      ).thenReturn(advanceEntity)

      val balance = advanceRecordService.getAdvanceBalance(advanceEntity.id)

      assertThat(balance.balanceOutstanding).isEqualTo(40)
      assertThat(balance.advanceAmount).isEqualTo(advanceEntity.amount)
      assertThat(balance.weeklyPaymentAmount).isEqualTo(advanceEntity.repaymentAmount)
      assertThat(balance.remainingPayments).isEqualTo(4)
      assertThat(balance.nextPaymentDate).isEqualTo(expectedNextPaymentDate)
    }

    @Test
    fun `Should roundup remaining payments if one is below the weekly repayment amount`() {
      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 50,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      val advancePaymentDebitToPrisonerTwo = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 31,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne, advancePaymentDebitToPrisonerTwo))

      whenever(
        advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id),
      ).thenReturn(advanceEntity)

      val balance = advanceRecordService.getAdvanceBalance(advanceEntity.id)

      assertThat(balance.balanceOutstanding).isEqualTo(19)
      assertThat(balance.advanceAmount).isEqualTo(advanceEntity.amount)
      assertThat(balance.weeklyPaymentAmount).isEqualTo(advanceEntity.repaymentAmount)
      assertThat(balance.remainingPayments).isEqualTo(2)
      assertThat(balance.nextPaymentDate).isEqualTo(expectedNextPaymentDate)
    }

    @ParameterizedTest
    @CsvSource("REPAID", "WRITTEN_OFF")
    fun `should return a zero balance if advance is not active`(status: AdvanceStatus) {
      val inactiveAdvance = AdvanceRecordEntity(
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "123",
        prisonNumber = "A123BX",
        prisonID = "LEI",
        amount = 10,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 1,
        reference = "",
        comment = "",
        createdBy = "TEST",
        updatedAt = Instant.now(),
        status = status,
      )

      whenever(
        advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id),
      ).thenReturn(inactiveAdvance)

      val balance = advanceRecordService.getAdvanceBalance(advanceEntity.id)

      assertThat(balance.balanceOutstanding).isEqualTo(0)
      assertThat(balance.advanceAmount).isEqualTo(inactiveAdvance.amount)
      assertThat(balance.weeklyPaymentAmount).isEqualTo(inactiveAdvance.repaymentAmount)
      assertThat(balance.remainingPayments).isEqualTo(0)
    }

    @Test
    fun `should return advance status`() {
      whenever(
        advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id),
      ).thenReturn(advanceEntity)

      val balanceResponse = advanceRecordService.getAdvanceBalance(advanceEntity.id)

      assertThat(balanceResponse.status).isEqualTo(advanceEntity.status)
    }
  }

  @Nested
  inner class WriteOffAdvanceFully {

    val advanceWriteOffRequest = AdvanceWriteOffRequest(
      writeOffDateTime = Instant.now(),
      writtenOffBy = "TEST",
      writtenOffAmount = advanceEntity.amount,
    )

    val writeOffRequestIdempotency = UUID.randomUUID()

    var writeOffAdvanceRecordResponse: AdvanceRecordResponse? = null

    var writeOffEntityCaptor: KArgumentCaptor<AdvanceWriteOffEntity> = argumentCaptor<AdvanceWriteOffEntity>()

    @BeforeEach
    fun setup() {
      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        advanceEntity,
      )

      whenever(advanceRecordRepository.save(any<AdvanceRecordEntity>())).thenAnswer { it.arguments[0] }

      whenever(advanceWriteOffRepository.save(writeOffEntityCaptor.capture())).thenAnswer { it.arguments[0] }

      val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = advanceEntity.amount,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.INITIAL_PAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordId(
          advanceEntity.id,
        ),
      ).thenReturn(emptyList())

      writeOffAdvanceRecordResponse = advanceRecordService.writeOffAdvance(
        advanceId = advanceId,
        request = advanceWriteOffRequest,
        idempotencyKey = writeOffRequestIdempotency,
      )
    }

    @Test
    fun `Should write-off advance`() {
      assertThat(writeOffAdvanceRecordResponse?.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)
    }

    @Test
    fun `Should store writeOff entity `() {
      verify(advanceWriteOffRepository, times(1)).save(any<AdvanceWriteOffEntity>())

      val writeOffEntity = writeOffEntityCaptor.firstValue
      assertThat(writeOffEntity.amount).isEqualTo(advanceWriteOffRequest.writtenOffAmount)
      assertThat(writeOffEntity.createdBy).isEqualTo(advanceWriteOffRequest.writtenOffBy)
      assertThat(writeOffEntity.createdAt).isEqualTo(advanceWriteOffRequest.writeOffDateTime)
      assertThat(writeOffEntity.idempotencyKey).isEqualTo(writeOffRequestIdempotency)
    }
  }

  @Nested
  inner class WriteOffRefundsChangeAdvanceStatus {

    val advanceWriteOffRefundRequest = AdvanceWriteOffRequest(
      writeOffDateTime = Instant.now(),
      writtenOffBy = "TEST",
      writtenOffAmount = advanceEntity.amount,
      isReversal = true,
    )

    var advanceRecordResponse: AdvanceRecordResponse? = null

    var writeOffEntityCaptor: KArgumentCaptor<AdvanceWriteOffEntity> = argumentCaptor<AdvanceWriteOffEntity>()

    var advanceEntityCaptor: KArgumentCaptor<AdvanceRecordEntity> = argumentCaptor<AdvanceRecordEntity>()

    val writtenOffAdvanceEntity = advanceEntity.copy(status = AdvanceStatus.WRITTEN_OFF, id = UUID.randomUUID())

    val paidOffAdvanceEntity = advanceEntity.copy(status = AdvanceStatus.REPAID, id = UUID.randomUUID())

    val advanceWriteOffEntity = AdvanceWriteOffEntity(
      advanceRecordId = writtenOffAdvanceEntity.id,
      amount = writtenOffAdvanceEntity.amount,
      createdBy = "TEST",
      createdAt = Instant.now(),
      writeOffAccountPostingType = PostingType.DR,
      idempotencyKey = UUID.randomUUID(),
    )

    val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
      advanceRecord = writtenOffAdvanceEntity,
      transactionId = UUID.randomUUID(),
      prisonerPostingType = PostingType.CR,
      amount = writtenOffAdvanceEntity.amount,
      timestamp = Instant.now(),
      createdBy = "TEST",
      idempotencyKey = UUID.randomUUID(),
      paymentType = AdvancePaymentType.INITIAL_PAYMENT,
    )

    val advancePaymentDebitToPrisoner = AdvancePaymentEntity(
      advanceRecord = writtenOffAdvanceEntity,
      transactionId = UUID.randomUUID(),
      prisonerPostingType = PostingType.DR,
      amount = writtenOffAdvanceEntity.amount,
      timestamp = Instant.now(),
      createdBy = "TEST",
      idempotencyKey = UUID.randomUUID(),
      paymentType = AdvancePaymentType.REPAYMENT,
    )

    @BeforeEach
    fun setup() {
      whenever(advanceRecordRepository.save(advanceEntityCaptor.capture())).thenAnswer { it.arguments[0] }

      whenever(advanceWriteOffRepository.save(writeOffEntityCaptor.capture())).thenAnswer { it.arguments[0] }
    }

    @Test
    fun `should update the advance status when refunding a written off advance`() {
      whenever { advanceRecordRepository.getAdvanceRecordEntityById(writtenOffAdvanceEntity.id) }.thenReturn(
        writtenOffAdvanceEntity,
      )

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordId(
          writtenOffAdvanceEntity.id,
        ),
      ).thenReturn(listOf(advanceWriteOffEntity))

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(writtenOffAdvanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      advanceRecordResponse = advanceRecordService.writeOffAdvance(
        advanceId = writtenOffAdvanceEntity.id,
        request = advanceWriteOffRefundRequest,
        idempotencyKey = UUID.randomUUID(),
      )

      val captureUpdatedAdvance = advanceEntityCaptor.firstValue

      assertThat(captureUpdatedAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)

      assertThat(advanceRecordResponse?.amount).isEqualTo(writtenOffAdvanceEntity.amount)
      assertThat(advanceRecordResponse?.status).isEqualTo(AdvanceStatus.ACTIVE)
    }

    @Test
    fun `should update the advance status when refunding a paid off advance`() {
      whenever { advanceRecordRepository.getAdvanceRecordEntityById(paidOffAdvanceEntity.id) }.thenReturn(
        paidOffAdvanceEntity,
      )

      whenever(
        advanceWriteOffRepository.findByAdvanceRecordId(
          paidOffAdvanceEntity.id,
        ),
      ).thenReturn(emptyList())

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(paidOffAdvanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisoner))

      advanceRecordResponse = advanceRecordService.writeOffAdvance(
        advanceId = paidOffAdvanceEntity.id,
        request = advanceWriteOffRefundRequest,
        idempotencyKey = UUID.randomUUID(),
      )

      val captureUpdatedAdvance = advanceEntityCaptor.firstValue

      assertThat(captureUpdatedAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)

      assertThat(advanceRecordResponse?.amount).isEqualTo(paidOffAdvanceEntity.amount)
      assertThat(advanceRecordResponse?.status).isEqualTo(AdvanceStatus.ACTIVE)
    }
  }

  @Nested
  inner class WriteOffAdvanceWithRepayments {
    val advanceId: UUID = UUID.randomUUID()

    var writeOffResponse: AdvanceRecordResponse? = null

    var writeOffEntityCaptor: KArgumentCaptor<AdvanceWriteOffEntity> = argumentCaptor<AdvanceWriteOffEntity>()

    val advanceRecordCaptor = argumentCaptor<AdvanceRecordEntity>()

    @BeforeEach
    fun setup() {
      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        advanceEntity,
      )

      lenient().whenever(advanceRecordRepository.save(advanceRecordCaptor.capture())).thenAnswer { it.arguments[0] }

      whenever(advanceWriteOffRepository.save(writeOffEntityCaptor.capture())).thenAnswer { it.arguments[0] }
    }

    @Test
    fun `Should fully write off an advance that has some repayments`() {
      val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = advanceEntity.amount,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.INITIAL_PAYMENT,
      )

      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 2000,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(advanceWriteOffRepository.findByAdvanceRecordId(advanceEntity.id)).thenReturn(emptyList())

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne))

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 8000,
      )

      writeOffResponse = advanceRecordService.writeOffAdvance(
        advanceId = advanceId,
        request = advanceWriteOffRequest,
        idempotencyKey = UUID.randomUUID(),
      )

      val writeOffEntity = writeOffEntityCaptor.firstValue
      assertThat(writeOffEntity.amount).isEqualTo(advanceWriteOffRequest.writtenOffAmount)

      val updatedEntity = advanceRecordCaptor.firstValue
      assertThat(updatedEntity.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)

      verify(advanceRecordRepository, times(1)).save(any())
    }

    @Test
    fun `Should partially write off an advance`() {
      whenever(advanceWriteOffRepository.findByAdvanceRecordId(advanceEntity.id)).thenReturn(emptyList())

      val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = advanceEntity.amount,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.INITIAL_PAYMENT,

      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 2000,
      )

      writeOffResponse = advanceRecordService.writeOffAdvance(
        advanceId = advanceId,
        request = advanceWriteOffRequest,
        idempotencyKey = UUID.randomUUID(),
      )

      val writeOffEntity = writeOffEntityCaptor.firstValue
      assertThat(writeOffEntity.amount).isEqualTo(advanceWriteOffRequest.writtenOffAmount)

      verify(advanceRecordRepository, never()).save(any())
    }
  }

  @Nested
  inner class WriteOffThrowsErrorIfInactiveAdvance {
    val advanceWriteOffRequest = AdvanceWriteOffRequest(
      writeOffDateTime = Instant.now(),
      writtenOffBy = "TEST",
      writtenOffAmount = 10L,
    )

    @ParameterizedTest(name = "{0}")
    @CsvSource("REPAID", "WRITTEN_OFF")
    fun `Should throw a bad request if the advance is`(advanceStatus: AdvanceStatus) {
      val differentAdvanceStatus = advanceEntity.copy(status = advanceStatus)

      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        differentAdvanceStatus,
      )

      val errorResponse = assertThrows<CustomException> {
        advanceRecordService.writeOffAdvance(
          advanceId = advanceId,
          request = advanceWriteOffRequest,
          idempotencyKey = UUID.randomUUID(),
        )
      }

      assertThat(errorResponse.status).isEqualTo(HttpStatus.BAD_REQUEST)
    }
  }

  @Nested
  inner class WriteOffThrowsErrorIfAmountWrittenOffIsIncorrect {
    val advanceWriteOffRequest = AdvanceWriteOffRequest(
      writeOffDateTime = Instant.now(),
      writtenOffBy = "TEST",
      writtenOffAmount = 10L,
    )

    @Test
    fun `Should throw a bad request if the amount written off is greater then the advance balance`() {
      val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = advanceEntity.amount,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.INITIAL_PAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      val overpaidWriteOffRequest = advanceWriteOffRequest.copy(writtenOffAmount = 10001L)

      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        advanceEntity,
      )

      val errorResponse = assertThrows<CustomException> {
        advanceRecordService.writeOffAdvance(
          advanceId = advanceId,
          request = overpaidWriteOffRequest,
          idempotencyKey = UUID.randomUUID(),
        )
      }

      assertThat(errorResponse.status).isEqualTo(HttpStatus.BAD_REQUEST)
    }

    @Test
    fun `Should throw a bad request if the amount written off is greater then the outstanding balance`() {
      val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = advanceEntity.amount,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.INITIAL_PAYMENT,
      )

      val advancePaymentDebitToPrisonerOne = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.DR,
        amount = 8000L,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.REPAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner, advancePaymentDebitToPrisonerOne))

      val overpaidWriteOffRequest = advanceWriteOffRequest.copy(writtenOffAmount = 3000L)

      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        advanceEntity,
      )

      val errorResponse = assertThrows<CustomException> {
        advanceRecordService.writeOffAdvance(
          advanceId = advanceId,
          request = overpaidWriteOffRequest,
          idempotencyKey = UUID.randomUUID(),
        )
      }

      assertThat(errorResponse.status).isEqualTo(HttpStatus.BAD_REQUEST)
      assertThat(errorResponse.message).contains("Write off amount should be less then or equal to the outstanding balance")
    }

    @Test
    fun `Should throw a bad request if the written off refund will make the balance greater than the initial advance amount`() {
      val advancePaymentCreditToPrisoner = AdvancePaymentEntity(
        advanceRecord = advanceEntity,
        transactionId = UUID.randomUUID(),
        prisonerPostingType = PostingType.CR,
        amount = advanceEntity.amount,
        timestamp = Instant.now(),
        createdBy = "TEST",
        idempotencyKey = UUID.randomUUID(),
        paymentType = AdvancePaymentType.INITIAL_PAYMENT,
      )

      whenever(
        advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceEntity.id),
      ).thenReturn(listOf(advancePaymentCreditToPrisoner))

      val writeOffRefundRequest = advanceWriteOffRequest.copy(
        writtenOffAmount = 1L,
        isReversal = true,
      )

      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        advanceEntity,
      )

      val errorResponse = assertThrows<CustomException> {
        advanceRecordService.writeOffAdvance(
          advanceId = advanceId,
          request = writeOffRefundRequest,
          idempotencyKey = UUID.randomUUID(),
        )
      }

      assertThat(errorResponse.status).isEqualTo(HttpStatus.BAD_REQUEST)
      assertThat(errorResponse.message).contains("Write off refund can not make the balance greater than the initial advance amount")
    }
  }

  @Nested
  inner class WriteOffIdempotency {

    val advanceWriteOffRequest = AdvanceWriteOffRequest(
      writeOffDateTime = Instant.now(),
      writtenOffBy = "TEST",
      writtenOffAmount = advanceEntity.amount,
    )

    val writeOffRequestIdempotency = UUID.randomUUID()

    val existingWriteOffEntity = AdvanceWriteOffEntity(
      advanceRecordId = advanceEntity.id,
      amount = advanceEntity.amount,
      createdBy = "TEST",
      createdAt = Instant.now(),
      writeOffAccountPostingType = PostingType.DR,
      idempotencyKey = writeOffRequestIdempotency,
    )

    @Test
    fun `should return existing write-off when one with the same idempotency key exists`() {
      whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
        advanceEntity,
      )

      whenever { advanceWriteOffRepository.getAdvanceWriteOffEntitiesByIdempotencyKey(writeOffRequestIdempotency) }.thenReturn(existingWriteOffEntity)

      val response = advanceRecordService.writeOffAdvance(
        advanceId = advanceId,
        request = advanceWriteOffRequest,
        idempotencyKey = writeOffRequestIdempotency,
      )

      assertThat(response).isEqualTo(AdvanceRecordResponse.fromEntity(advanceEntity))
      verify(advanceRecordRepository, never()).save(any())
      verify(advanceWriteOffRepository, never()).save(any())
      verify(generalLedgerApiClient, never()).postTransaction(any(), any())
    }
  }

  @Nested
  inner class GetPrisonerRepayments {

    private fun createRepaymentEntity(
      timestamp: Instant,
      postingType: PostingType = PostingType.DR,
      amount: Long = 1,
      paymentType: AdvancePaymentType = AdvancePaymentType.REPAYMENT,
    ) = AdvancePaymentEntity(
      advanceRecord = advanceEntity,
      transactionId = UUID.randomUUID(),
      prisonerPostingType = postingType,
      amount = amount,
      timestamp = timestamp,
      createdBy = "TEST",
      idempotencyKey = UUID.randomUUID(),
      paymentType = paymentType,
    )

    private fun createWriteOffEntity(timestamp: Instant, postingType: PostingType = PostingType.DR) = AdvanceWriteOffEntity(
      advanceRecordId = advanceEntity.id,
      createdAt = timestamp,
      writeOffAccountPostingType = postingType,
      amount = 234,
      createdBy = "TEST",
      idempotencyKey = UUID.randomUUID(),
    )

    val advanceId = advanceEntity.id

    @Nested
    inner class Errors {
      @Test
      fun `should throw 404 error when advanceRecord does not exist`() {
        val advanceId = UUID.randomUUID()
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(null)

        val error = assertThrows<CustomException> {
          advanceRecordService.getPrisonerRepayments(
            advanceId = advanceId,
            pageNumber = 1,
            pageSize = 25,
          )
        }

        assertThat(error.status).isEqualTo(HttpStatus.NOT_FOUND)
      }
    }

    @Nested
    inner class SuccessState {
      @BeforeEach()
      fun setup() {
        whenever { advanceRecordRepository.getAdvanceRecordEntityById(advanceId) }.thenReturn(
          advanceEntity,
        )
      }

      @Test
      fun `should return no records when there aren't any`() {
        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(0)
        assertThat(response.totalPages).isEqualTo(0)
        assertThat(response.totalElements).isEqualTo(0)
      }

      @Test
      fun `should return payments when there are`() {
        val now = Instant.now()
        val oldestPayment = createRepaymentEntity(now)
        val newestPayment = createRepaymentEntity(now.plusSeconds(120))
        val newerPayment = createRepaymentEntity(now.plusSeconds(60))

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(oldestPayment, newestPayment, newerPayment))

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(emptyList())

        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(3)
        assertThat(response.totalPages).isEqualTo(1)
        assertThat(response.totalElements).isEqualTo(3)

        assertThat(response.content[0].id).isEqualTo(newestPayment.id)
        assertThat(response.content[1].id).isEqualTo(newerPayment.id)
        assertThat(response.content[2].id).isEqualTo(oldestPayment.id)

        assertThat(response.content[0].amount).isEqualTo(newestPayment.amount)
        assertThat(response.content[0].createdBy).isEqualTo(newestPayment.createdBy)
        assertThat(response.content[0].description).isEqualTo("Payment")
        assertThat(response.content[0].createdAt).isEqualTo(newestPayment.timestamp)
        assertThat(response.content[0].location).isEqualTo(advanceEntity.prisonID)
        assertThat(response.content[0].advanceId).isEqualTo(advanceEntity.id)
      }

      @Test
      fun `should return write-offs when there are`() {
        val now = Instant.now()
        val oldestWriteOff = createWriteOffEntity(now)
        val newestWriteOff = createWriteOffEntity(now.plusSeconds(120))
        val newerWriteOff = createWriteOffEntity(now.plusSeconds(60))

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(emptyList())

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(oldestWriteOff, newestWriteOff, newerWriteOff))

        advanceWriteOffRepository.saveAllAndFlush(listOf(newerWriteOff, oldestWriteOff, newestWriteOff))

        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(3)
        assertThat(response.totalPages).isEqualTo(1)
        assertThat(response.totalElements).isEqualTo(3)

        assertThat(response.content[0].id).isEqualTo(newestWriteOff.id)
        assertThat(response.content[1].id).isEqualTo(newerWriteOff.id)
        assertThat(response.content[2].id).isEqualTo(oldestWriteOff.id)

        assertThat(response.content[0].amount).isEqualTo(newestWriteOff.amount)
        assertThat(response.content[0].createdBy).isEqualTo(newestWriteOff.createdBy)
        assertThat(response.content[0].description).isEqualTo("Written off")
        assertThat(response.content[0].createdAt).isEqualTo(newestWriteOff.createdAt)
        assertThat(response.content[0].location).isEqualTo(advanceEntity.prisonID)
        assertThat(response.content[0].advanceId).isEqualTo(advanceEntity.id)
      }

      @Test
      fun `should return both write-offs and payments ordered correctly`() {
        val now = Instant.now()

        val oldest = createRepaymentEntity(now)
        val older = createWriteOffEntity(now.plusSeconds(60))
        val newer = createRepaymentEntity(now.plusSeconds(120))
        val newest = createWriteOffEntity(now.plusSeconds(180))

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(newer, oldest))

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(older, newest))

        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(4)
        assertThat(response.totalPages).isEqualTo(1)
        assertThat(response.totalElements).isEqualTo(4)

        assertThat(response.content[0].id).isEqualTo(newest.id)
        assertThat(response.content[1].id).isEqualTo(newer.id)
        assertThat(response.content[2].id).isEqualTo(older.id)
        assertThat(response.content[3].id).isEqualTo(oldest.id)

        assertThat(response.content[0].amount).isEqualTo(newest.amount)
        assertThat(response.content[0].createdBy).isEqualTo(newest.createdBy)
        assertThat(response.content[0].description).isEqualTo("Written off")
        assertThat(response.content[0].createdAt).isEqualTo(newest.createdAt)
        assertThat(response.content[0].location).isEqualTo(advanceEntity.prisonID)
        assertThat(response.content[0].advanceId).isEqualTo(advanceEntity.id)
      }

      @Test
      fun `should return fall back to order by id when they have the same timestamp`() {
        val now = Instant.now()
        val payment = createRepaymentEntity(now)
        val writeOff = createWriteOffEntity(now)

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(payment))

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(writeOff))

        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(2)
        assertThat(response.totalPages).isEqualTo(1)
        assertThat(response.totalElements).isEqualTo(2)

        val lowestId = listOf(payment.id, writeOff.id).min()
        val higherId = listOf(payment.id, writeOff.id).max()

        assertThat(response.content[0].id).isEqualTo(higherId)
        assertThat(response.content[1].id).isEqualTo(lowestId)
      }

      @Test
      fun `should return second page`() {
        val mockPayments = mutableListOf<AdvancePaymentEntity>()
        repeat(11) {
          val payment = createRepaymentEntity(Instant.now())
          mockPayments.add(payment)
        }

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(mockPayments)

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(emptyList())

        val secondResponse = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 2,
          pageSize = 10,
        )

        assertThat(secondResponse.content).hasSize(1)
        assertThat(secondResponse.totalPages).isEqualTo(2)
        assertThat(secondResponse.totalElements).isEqualTo(11)
      }

      @ParameterizedTest
      @CsvSource(
        "DR, Written off",
        "CR, Reversal written off",
      )
      fun `Should return correct write-off description`(postingType: PostingType, expectedDescription: String) {
        val now = Instant.now()
        val writeOff = createWriteOffEntity(now, postingType)

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(emptyList())

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(writeOff))

        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(1)
        assertThat(response.totalPages).isEqualTo(1)
        assertThat(response.totalElements).isEqualTo(1)

        assertThat(response.content[0].id).isEqualTo(writeOff.id)

        assertThat(response.content[0].amount).isEqualTo(writeOff.amount)
        assertThat(response.content[0].createdBy).isEqualTo(writeOff.createdBy)
        assertThat(response.content[0].description).isEqualTo(expectedDescription)
        assertThat(response.content[0].createdAt).isEqualTo(writeOff.createdAt)
        assertThat(response.content[0].location).isEqualTo(advanceEntity.prisonID)
        assertThat(response.content[0].advanceId).isEqualTo(advanceEntity.id)
      }

      @ParameterizedTest
      @CsvSource(
        "INITIAL_PAYMENT, DR, Advance credit",
        "REPAYMENT, CR, Payment",
        "REVERSAL_PAYMENT, CR, Reversal payment",
      )
      fun `Should return correct payment description`(paymentType: AdvancePaymentType, postingType: PostingType, expectedDescription: String) {
        val now = Instant.now()
        val payment = createRepaymentEntity(now, postingType, 10, paymentType)

        whenever { advancePaymentRepository.findAdvancePaymentEntitiesByAdvanceRecordId(advanceId) }
          .thenReturn(listOf(payment))

        whenever { advanceWriteOffRepository.findByAdvanceRecordId(advanceId) }
          .thenReturn(emptyList())

        val response = advanceRecordService.getPrisonerRepayments(
          advanceId = advanceId,
          pageNumber = 1,
          pageSize = 25,
        )

        assertThat(response.content).hasSize(1)
        assertThat(response.totalPages).isEqualTo(1)
        assertThat(response.totalElements).isEqualTo(1)

        assertThat(response.content[0].id).isEqualTo(payment.id)

        assertThat(response.content[0].amount).isEqualTo(payment.amount)
        assertThat(response.content[0].createdBy).isEqualTo(payment.createdBy)
        assertThat(response.content[0].createdAt).isEqualTo(payment.timestamp)
        assertThat(response.content[0].location).isEqualTo(advanceEntity.prisonID)
        assertThat(response.content[0].advanceId).isEqualTo(advanceEntity.id)
        assertThat(response.content[0].description).isEqualTo(expectedDescription)
      }
    }
  }

  @Nested
  inner class MigrateAdvance {

    val migrationRequest = AdvanceMigrationRequest(
      legacyPaymentProfileId = 1111,
      legacyInformationNumber = "1234-1",
      prisonNumber = "A134ABC",
      prisonID = "LEI",
      amountIssued = 100L,
      amountOutstanding = 80L,
      createdOn = Instant.now(),
      migrationTimestamp = Instant.now(),
      repaymentStartDate = Instant.now(),
      repaymentAmount = 10L,
      reference = "",
      comment = "",
      createdBy = "TEST",
      status = AdvanceStatus.ACTIVE,
      legacyTransactionId = 12345,
    )

    @Test
    fun `Should create a Advance Balance Migration record and Advance Record`() {
      advanceRecordService.migrateAdvance(migrationRequest)

      val advanceCaptor = argumentCaptor<AdvanceRecordEntity>()

      verify(advanceRecordRepository, times(1)).save(advanceCaptor.capture())

      val advanceRecordEntity = advanceCaptor.firstValue

      assertThat(advanceRecordEntity)
        .usingRecursiveComparison()
        .ignoringFields("id", "updatedAt")
        .isEqualTo(migrationRequest.toAdvanceRecordEntity())

      val migrationCaptor = argumentCaptor<AdvanceBalanceMigrationEntity>()
      verify(migrationBalanceRepository, times(1)).save(migrationCaptor.capture())

      assertThat(migrationCaptor.firstValue)
        .usingRecursiveComparison()
        .ignoringFields("id", "updatedAt")
        .isEqualTo(migrationRequest.toAdvanceBalanceMigrationEntity(advanceRecordEntity))
    }

    @Test
    fun `Should not save new records if a record exists with the same legacyPaymentProfileId`() {
      val returnedEntity = migrationRequest.toAdvanceRecordEntity()

      whenever {
        advanceRecordRepository.getAdvanceRecordByLegacyPaymentProfileId(migrationRequest.legacyPaymentProfileId)
      }.thenReturn(returnedEntity)

      advanceRecordService.migrateAdvance(migrationRequest)

      verify(advanceRecordRepository, times(0)).save(any())
      verify(migrationBalanceRepository, times(0)).save(any())
    }
  }

  @Nested
  @DisplayName("mergeAdvances")
  inner class MergeAdvancesTest {
    private val survivedPrisonNumber = "A123AA"
    private val mergedPrisonNumber = "X999ZX"

    @Test
    fun `should merge advances by prisonNumber`() {
      val mockAdvances = listOf(
        AdvanceRecordEntity(
          legacyPaymentProfileId = 12345,
          legacyInformationNumber = "12345-1",
          prisonNumber = mergedPrisonNumber,
          prisonID = "LEI",
          amount = 100,
          createdOn = Instant.now(),
          repaymentStartDate = Instant.now(),
          repaymentAmount = 1,
          reference = "",
          comment = "",
          createdBy = "",
          updatedAt = Instant.now(),
          status = AdvanceStatus.ACTIVE,
          updatedBy = "",
        ),
        AdvanceRecordEntity(
          legacyPaymentProfileId = 12346,
          legacyInformationNumber = "12346-1",
          prisonNumber = mergedPrisonNumber,
          prisonID = "LEI",
          amount = 99,
          createdOn = Instant.now(),
          repaymentStartDate = Instant.now(),
          repaymentAmount = 1,
          reference = "",
          comment = "",
          createdBy = "",
          updatedAt = Instant.now(),
          status = AdvanceStatus.ACTIVE,
          updatedBy = "",
        ),
      )

      whenever {
        advanceRecordRepository.findByPrisonNumber(mergedPrisonNumber)
      }.thenReturn(mockAdvances)

      val entityUpdateCaptor = argumentCaptor<List<AdvanceRecordEntity>>()

      whenever { advanceRecordRepository.saveAll(entityUpdateCaptor.capture()) }.thenAnswer { it.arguments[0] }

      advanceRecordService.mergeAdvances(survivedPrisonNumber = survivedPrisonNumber, removedPrisonNumber = mergedPrisonNumber)

      entityUpdateCaptor.firstValue.withIndex().forEach { (i, advance) ->
        assertThat(mockAdvances[i].legacyPaymentProfileId).isEqualTo(advance.legacyPaymentProfileId)
        assertThat(advance.prisonNumber).isEqualTo(survivedPrisonNumber)
        assertThat(advance.updatedBy).isEqualTo("DPS-Merge-Event")
      }
    }
  }

  @Nested
  inner class UpdateAdvance {

    @Test
    fun `should update existing advance with new comment`() {
      val expectedComment = "hello there"
      val expectedUpdatedBy = "TEST"

      val prisonNumber = "A123XZ"
      val prisonID = "LEI"

      val advanceEntity = AdvanceRecordEntity(
        legacyPaymentProfileId = 1,
        legacyInformationNumber = "123456",
        prisonNumber = prisonNumber,
        prisonID = prisonID,
        amount = 100,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 100,
        reference = "",
        comment = "hello",
        createdBy = "TEST",
        status = AdvanceStatus.ACTIVE,
        updatedAt = null,
        updatedBy = "",
      )

      whenever(advanceRecordRepository.getAdvanceRecordEntityById(advanceEntity.id)).thenReturn(advanceEntity)

      val advanceUpdateCaptor = argumentCaptor<AdvanceRecordEntity>()

      whenever { advanceRecordRepository.save(advanceUpdateCaptor.capture()) }.thenAnswer { it.arguments[0] }

      val advanceUpdateRequest = AdvanceUpdateRequest(
        comment = expectedComment,
        updatedBy = expectedUpdatedBy,
      )

      val response = advanceRecordService.updateAdvance(advanceEntity.id, advanceUpdateRequest)

      val updatedAdvance = advanceUpdateCaptor.firstValue

      assertThat(updatedAdvance.updatedBy).isEqualTo(expectedUpdatedBy)
      assertThat(updatedAdvance.comment).isEqualTo(expectedComment)

      assertThat(response.comment).isEqualTo(expectedComment)
      assertThat(response.updatedBy).isEqualTo(expectedUpdatedBy)
    }

    @Test
    fun `should throw not found exception when the advance record does not exist`() {
      val expectedComment = "hello there"
      val expectedUpdatedBy = "TEST"

      whenever(advanceRecordRepository.getAdvanceRecordEntityById(any())).thenReturn(null)

      val advanceUpdateRequest = AdvanceUpdateRequest(
        comment = expectedComment,
        updatedBy = expectedUpdatedBy,
      )

      val error = assertThrows<CustomException> {
        advanceRecordService.updateAdvance(advanceEntity.id, advanceUpdateRequest)
      }

      assertThat(error.status).isEqualTo(HttpStatus.NOT_FOUND)
    }
  }
}
