package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RO
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RW
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension.Companion.generalLedgerApi
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.HmppsAuthApiExtension
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.HmppsAuthApiExtension.Companion.hmppsAuth
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceRecordEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.generalledger.ErrorResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRepaymentRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRecordResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRepaymentResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.PagedResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceRecordRepository
import java.time.Instant
import java.util.UUID

@ExtendWith(GeneralLedgerApiExtension::class, HmppsAuthApiExtension::class)
class AdvanceRepaymentTest : IntegrationTestBase() {

  @Autowired lateinit var advanceRecordRepository: AdvanceRecordRepository

  @BeforeEach
  fun clearDB() {
    integrationTestHelpers.clearDB()
    hmppsAuth.stubGrantToken()
    generalLedgerApi.resetAll()
  }

  val prisonerNumber = "A1234AA"
  val prisonId = "LEI"
  val prisonerSubAccountId: UUID = UUID.randomUUID()
  val prisonSubAccountId: UUID = UUID.randomUUID()
  val prisonParentAccountId: UUID = UUID.randomUUID()
  val prisonerParentAccountId: UUID = UUID.randomUUID()

  @Test
  fun `should repay an advance and return 201`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 10,
      prisonId = prisonId,
      repaymentAmount = 5,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val request = CreateAdvanceRepaymentRequest(
      amount = 1,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    val glUUID = UUID.randomUUID()
    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonSubAccountId.toString(),
      debtorSubAccountUuid = prisonerSubAccountId.toString(),
      returnUUID = glUUID,
      amount = request.amount,
      legacyTransactionId = request.legacyTransactionId.toString(),
    )

    val response = webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.id).isNotNull()
    assertThat(response.advanceId).isEqualTo(advanceCreated.id)
    assertThat(response.amount).isEqualTo(request.amount)
    assertThat(response.createdAt).isEqualTo(request.createdAt)
    assertThat(response.createdBy).isEqualTo(request.createdBy)
    assertThat(response.legacyTransactionId).isEqualTo(request.legacyTransactionId)
    assertThat(response.entrySequence).isEqualTo(request.entrySequence)
    assertThat(response.description).isEqualTo(request.description)
    assertThat(response.transactionId).isEqualTo(glUUID)
  }

  @Test
  fun `should change the status to repaid if the repayment zeros the balance`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 10,
      prisonId = prisonId,
      repaymentAmount = 5,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val request = CreateAdvanceRepaymentRequest(
      amount = 10,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonSubAccountId.toString(),
      debtorSubAccountUuid = prisonerSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = request.amount,
      legacyTransactionId = request.legacyTransactionId.toString(),
    )

    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    val prisonerAdvances = webTestClient.get().uri("/advances/${advanceCreated.prisonNumber}")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .exchange()
      .expectStatus()
      .isOk
      .expectBody<PagedResponse<AdvanceRecordResponse>>()
      .returnResult()
      .responseBody!!

    assertThat(prisonerAdvances.content).hasSize(1)

    val responseAdvance = prisonerAdvances.content[0]
    assertThat(responseAdvance.id).isEqualTo(advanceCreated.id)
    assertThat(responseAdvance.status).isEqualTo(AdvanceStatus.REPAID)
  }

  @Test
  fun `should refund an advance repayment if postingtype is CR`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 100,
      prisonId = prisonId,
      repaymentAmount = 10,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val repaymentResponse = this.integrationTestHelpers.repayAdvance(
      advanceId = advanceCreated.id,
      repaymentAmount = 10,
      prisonSubAccountId = prisonSubAccountId,
      prisonerSubAccountId = prisonerSubAccountId,
    )

    val advanceBalanceResponseBeforeRefund = this.integrationTestHelpers.getBalance(advanceCreated.id)
    assertThat(advanceBalanceResponseBeforeRefund.balanceOutstanding).isEqualTo(90)

    val creditRepaymentRequest = CreateAdvanceRepaymentRequest(
      amount = 10,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
      isReversal = true,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonerSubAccountId.toString(),
      debtorSubAccountUuid = prisonSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = creditRepaymentRequest.amount,
      legacyTransactionId = creditRepaymentRequest.legacyTransactionId.toString(),
    )

    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(creditRepaymentRequest)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    val advanceBalanceResponseAfterRefund = this.integrationTestHelpers.getBalance(advanceCreated.id)

    assertThat(repaymentResponse.amount).isEqualTo(10)
    assertThat(advanceBalanceResponseAfterRefund.balanceOutstanding).isEqualTo(100)
  }

  @Test
  fun `should refund an advance repayment for a paid-off advance and change the advance status back to active`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 100,
      prisonId = prisonId,
      repaymentAmount = 10,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val repaymentResponse = this.integrationTestHelpers.repayAdvance(
      advanceId = advanceCreated.id,
      repaymentAmount = 100,
      prisonSubAccountId = prisonSubAccountId,
      prisonerSubAccountId = prisonerSubAccountId,
    )

    var prisonerAdvances = this.integrationTestHelpers.getAdvances(advanceCreated.prisonNumber).content
    assertThat(prisonerAdvances).hasSize(1)
    val paidOffAdvance = prisonerAdvances.first()
    assertThat(paidOffAdvance.status).isEqualTo(AdvanceStatus.REPAID)

    val refundRequest = CreateAdvanceRepaymentRequest(
      amount = 100,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
      isReversal = true,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonerSubAccountId.toString(),
      debtorSubAccountUuid = prisonSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = refundRequest.amount,
      legacyTransactionId = refundRequest.legacyTransactionId.toString(),
    )

    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(refundRequest)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    val advanceBalanceResponseAfterRefund = this.integrationTestHelpers.getBalance(advanceCreated.id)

    assertThat(repaymentResponse.amount).isEqualTo(100)
    assertThat(advanceBalanceResponseAfterRefund.balanceOutstanding).isEqualTo(100)

    prisonerAdvances = this.integrationTestHelpers.getAdvances(advanceCreated.prisonNumber).content
    assertThat(prisonerAdvances).hasSize(1)
    val activeAdvance = prisonerAdvances.first()
    assertThat(activeAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)
  }

  @Test
  fun `should refund an advance repayment for a written-off advance and change the advance status back to active`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 100,
      prisonId = prisonId,
      repaymentAmount = 10,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val repaymentResponse = this.integrationTestHelpers.repayAdvance(
      advanceId = advanceCreated.id,
      repaymentAmount = 10,
      prisonSubAccountId = prisonSubAccountId,
      prisonerSubAccountId = prisonerSubAccountId,
    )

    this.integrationTestHelpers.writeOffAdvance(
      advanceId = advanceCreated.id,
      amount = 90,
      writeOffTime = Instant.now(),
    )

    var prisonerAdvances = this.integrationTestHelpers.getAdvances(advanceCreated.prisonNumber).content
    assertThat(prisonerAdvances).hasSize(1)
    val paidOffAdvance = prisonerAdvances.first()
    assertThat(paidOffAdvance.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)

    val refundRequest = CreateAdvanceRepaymentRequest(
      amount = 10,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
      isReversal = true,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonerSubAccountId.toString(),
      debtorSubAccountUuid = prisonSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = refundRequest.amount,
      legacyTransactionId = refundRequest.legacyTransactionId.toString(),
    )

    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(refundRequest)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    val advanceBalanceResponseAfterRefund = this.integrationTestHelpers.getBalance(advanceCreated.id)

    assertThat(repaymentResponse.amount).isEqualTo(10)
    assertThat(advanceBalanceResponseAfterRefund.balanceOutstanding).isEqualTo(10)

    prisonerAdvances = this.integrationTestHelpers.getAdvances(advanceCreated.prisonNumber).content
    assertThat(prisonerAdvances).hasSize(1)
    val activeAdvance = prisonerAdvances.first()
    assertThat(activeAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)
  }

  @Test
  fun `Should return 201 when the same payment is sent multiple time and not create a new record`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 10,
      prisonId = prisonId,
      repaymentAmount = 5,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val request = CreateAdvanceRepaymentRequest(
      amount = advanceCreated.amount,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    val glUUID = UUID.randomUUID()
    val idempotencyKey = UUID.randomUUID()

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonSubAccountId.toString(),
      debtorSubAccountUuid = prisonerSubAccountId.toString(),
      returnUUID = glUUID,
      amount = request.amount,
      legacyTransactionId = request.legacyTransactionId.toString(),
    )

    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(idempotencyKey))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    val advanceBalance = this.integrationTestHelpers.getBalance(advanceCreated.id)

    assertThat(advanceBalance.balanceOutstanding).isEqualTo(0)
    assertThat(advanceBalance.status).isEqualTo(AdvanceStatus.REPAID)

    // idempotent request
    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(idempotencyKey))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    assertThat(advanceBalance.balanceOutstanding).isEqualTo(0)
    assertThat(advanceBalance.status).isEqualTo(AdvanceStatus.REPAID)
  }

  @Test
  fun `should return 400 if a refund would make the outstanding amount greater than issued advance amount`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 100,
      prisonId = prisonId,
      repaymentAmount = 10,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val refundRequest = CreateAdvanceRepaymentRequest(
      amount = 1,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
      isReversal = true,
    )

    val error = webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(refundRequest)
      .exchange()
      .expectStatus()
      .isBadRequest
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(error.userMessage).contains("Amount outstanding cannot be greater than issued amount")
  }

  @Test
  fun `should return 400 if the advanceId is not a UUID`() {
    val request = CreateAdvanceRepaymentRequest(
      amount = 111,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    val response = webTestClient.post().uri("/advances/INVALID/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isBadRequest
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.userMessage).isEqualTo("Parameter 'advanceId' must be of type UUID")
    assertThat(response.developerMessage).contains("Method parameter 'advanceId': Failed to convert value of type 'java.lang.String' to required type 'java.util.UUID'")
  }

  @Test
  fun `should return 400 if the idempotency is missing`() {
    val request = CreateAdvanceRepaymentRequest(
      amount = 11,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    val response = webTestClient.post().uri("/advances/${UUID.randomUUID()}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isBadRequest
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.userMessage).isEqualTo("Validation failure")

    assertThat(response.developerMessage).isEqualTo("Required request header 'Idempotency-Key' for method parameter type UUID is not present")
  }

  @Test
  fun `should return 400 if you are overpaying an advance`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 10,
      prisonId = prisonId,
      repaymentAmount = 5,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val request = CreateAdvanceRepaymentRequest(
      amount = 999999999,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonSubAccountId.toString(),
      debtorSubAccountUuid = prisonerSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = request.amount,
      legacyTransactionId = request.legacyTransactionId.toString(),
    )

    val response = webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isBadRequest
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.userMessage).isEqualTo("Repayments cannot exceed the balance of the advance record")
  }

  @Test
  fun `should return 400 if you are repaying an advance which is repaid`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 10,
      prisonId = prisonId,
      repaymentAmount = 5,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val request = CreateAdvanceRepaymentRequest(
      amount = 10,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonSubAccountId.toString(),
      debtorSubAccountUuid = prisonerSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = request.amount,
      legacyTransactionId = request.legacyTransactionId.toString(),
    )

    webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    val prisonerAdvances = webTestClient.get().uri("/advances/${advanceCreated.prisonNumber}")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .exchange()
      .expectStatus()
      .isOk
      .expectBody<PagedResponse<AdvanceRecordResponse>>()
      .returnResult()
      .responseBody!!

    assertThat(prisonerAdvances.content).hasSize(1)

    val responseAdvance = prisonerAdvances.content[0]
    assertThat(responseAdvance.id).isEqualTo(advanceCreated.id)
    assertThat(responseAdvance.status).isEqualTo(AdvanceStatus.REPAID)

    val requestOverPayment = CreateAdvanceRepaymentRequest(
      amount = 9999,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonSubAccountId.toString(),
      debtorSubAccountUuid = prisonerSubAccountId.toString(),
      returnUUID = UUID.randomUUID(),
      amount = requestOverPayment.amount,
      legacyTransactionId = request.legacyTransactionId.toString(),
    )

    val response = webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isBadRequest
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.userMessage).isEqualTo("Cannot repay an advance with the status of REPAID")
  }

  @Test
  fun `should return 400 if you are repaying an advance which is written-off`() {
    val advanceRecordEntity = AdvanceRecordEntity(
      legacyPaymentProfileId = 234,
      legacyInformationNumber = "123",
      prisonNumber = "A1234BC",
      prisonID = "LEI",
      amount = 123,
      createdOn = Instant.now(),
      repaymentStartDate = Instant.now(),
      repaymentAmount = 1,
      reference = "",
      comment = "",
      createdBy = "TEST",
      updatedAt = Instant.now(),
      status = AdvanceStatus.WRITTEN_OFF,
    )

    advanceRecordRepository.saveAndFlush(advanceRecordEntity)

    val requestPayment = CreateAdvanceRepaymentRequest(
      amount = 12,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    val response = webTestClient.post().uri("/advances/${advanceRecordEntity.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(requestPayment)
      .exchange()
      .expectStatus()
      .isBadRequest
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.userMessage).isEqualTo("Cannot repay an advance with the status of WRITTEN_OFF")
  }

  @Test
  fun `should return 403 forbidden when using the incorrect role`() {
    val requestPayment = CreateAdvanceRepaymentRequest(
      amount = 12,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    webTestClient.post().uri("/advances/${UUID.randomUUID()}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(requestPayment)
      .exchange()
      .expectStatus().isForbidden
  }

  @Test
  fun `Should return 404 if the advanceId does not exist`() {
    val request = CreateAdvanceRepaymentRequest(
      amount = 1,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    webTestClient.post().uri("/advances/${UUID.randomUUID()}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isNotFound
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!
  }

  @Test
  fun `should return 502 when GL service is returning an error`() {
    val advanceCreated = this.integrationTestHelpers.createAdvance(
      prisonNumber = prisonerNumber,
      legacyPaymentProfileId = 123,
      legacyInformationNumber = "1234",
      amount = 10,
      prisonId = prisonId,
      repaymentAmount = 5,
      status = AdvanceStatus.ACTIVE,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonParentAccountId = prisonParentAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
    )

    val request = CreateAdvanceRepaymentRequest(
      amount = 1,
      legacyTransactionId = 22222,
      createdAt = Instant.now(),
      createdBy = "TEST",
      description = "Test description",
      entrySequence = 2,
    )

    generalLedgerApi.resetAll()

    integrationTestHelpers.stubGetSubAccounts(
      prisonId = prisonId,
      prisonNumber = prisonerNumber,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonerParentAccountId = prisonParentAccountId,
      prisonParentAccountId = prisonerParentAccountId,
    )

    generalLedgerApi.stubPostTransactionReturnsInternalServerError()

    val response = webTestClient.post().uri("/advances/${advanceCreated.id}/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus().isEqualTo(HttpStatus.BAD_GATEWAY)
      .expectBody<ErrorResponse>()
      .returnResult()
      .responseBody!!

    assertThat(response.userMessage).isEqualTo("Bad Gateway - General Ledger Unreachable or throwing an error")
  }
}
