package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration

import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RO
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RW
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension.Companion.generalLedgerApi
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.HmppsAuthApiExtension
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.HmppsAuthApiExtension.Companion.hmppsAuth
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.generalledger.ErrorResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceUpdateRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceWriteOffRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRecordRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRecordResponse
import wiremock.org.eclipse.jetty.http.HttpStatus
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@ExtendWith(GeneralLedgerApiExtension::class, HmppsAuthApiExtension::class)
class RecordIntegrationTest : IntegrationTestBase() {

  @BeforeEach
  fun clearDB() {
    integrationTestHelpers.clearDB()
    hmppsAuth.stubGrantToken()
    generalLedgerApi.resetAll()
  }

  @Nested
  inner class PostAdvanceRecord {
    val prisonId = "LEI"
    val prisonNumber = "A1234BC"
    val idempotencyKey = UUID.randomUUID()

    val prisonerParentAccountId = UUID.randomUUID()
    val prisonerSubAccountId = UUID.randomUUID()

    val prisonParentAccountId = UUID.randomUUID()
    val prisonSubAccountId = UUID.randomUUID()

    @BeforeEach
    fun setup() {
      generalLedgerApi.stubGetSubAccount(
        parentReference = prisonId,
        subAccountReference = "1502:ADV",
        subAccountID = prisonSubAccountId,
        parentAccountId = prisonParentAccountId,
      )

      generalLedgerApi.stubGetSubAccount(
        parentReference = prisonNumber,
        subAccountReference = "SPENDS",
        subAccountID = prisonerSubAccountId,
        parentAccountId = prisonerParentAccountId,
      )
    }

    @Test
    fun `should return 201 and the created record`() {
      val advanceRecordRequest = CreateAdvanceRecordRequest(
        legacyPaymentProfileId = 1234,
        legacyInformationNumber = "5678",
        prisonNumber = prisonNumber,
        prisonID = prisonId,
        amount = 10,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 1,
        reference = "REF",
        createdBy = "USER",
        status = AdvanceStatus.ACTIVE,
        legacyTransactionId = 123,
      )

      val glUUIDToReturn = UUID.randomUUID()
      generalLedgerApi.stubPostTransaction(
        creditorSubAccountUuid = prisonerSubAccountId.toString(),
        debtorSubAccountUuid = prisonSubAccountId.toString(),
        returnUUID = glUUIDToReturn,
        amount = advanceRecordRequest.amount,
        legacyTransactionId = advanceRecordRequest.legacyTransactionId.toString(),
      )

      val responseBody = webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.id).isNotNull
      assertThat(responseBody.legacyInformationNumber).isEqualTo(advanceRecordRequest.legacyInformationNumber)
      assertThat(responseBody.generalLedgerUUID).isEqualTo(glUUIDToReturn)
      generalLedgerApi.verify(1, postRequestedFor(urlPathMatching("/transactions")))
    }

    @Test
    fun `should return 201 if the payment profile id already exists`() {
      val advanceTime = Instant.now().truncatedTo(ChronoUnit.MILLIS)
      val advanceRecordRequest = CreateAdvanceRecordRequest(
        legacyPaymentProfileId = 1234,
        legacyInformationNumber = "5678",
        prisonNumber = prisonNumber,
        prisonID = prisonId,
        amount = 10,
        createdOn = advanceTime,
        repaymentStartDate = advanceTime,
        repaymentAmount = 1,
        reference = "REF",
        createdBy = "USER",
        status = AdvanceStatus.ACTIVE,
        legacyTransactionId = 123,
      )

      generalLedgerApi.stubPostTransaction(
        creditorSubAccountUuid = prisonerSubAccountId.toString(),
        debtorSubAccountUuid = prisonSubAccountId.toString(),
        returnUUID = UUID.randomUUID(),
        amount = advanceRecordRequest.amount,
        legacyTransactionId = advanceRecordRequest.legacyTransactionId.toString(),
      )

      val responseBody1 = webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      val responseBody2 = webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody1).isEqualTo(responseBody2)
      generalLedgerApi.verify(2, postRequestedFor(urlPathMatching("/transactions")))
    }

    @Test
    fun `should return 400 bad request if Idempotency-Key is missing`() {
      val advanceRecordRequest = CreateAdvanceRecordRequest(
        legacyPaymentProfileId = 1234,
        legacyInformationNumber = "5678",
        prisonNumber = prisonNumber,
        prisonID = prisonId,
        amount = 10,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 1,
        reference = "REF",
        createdBy = "USER",
        status = AdvanceStatus.ACTIVE,
        legacyTransactionId = 123,
      )

      webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
    }

    @Test
    fun `should return 400 bad request if transaction or advance cannot be found on attempted idempotent retrieval`() {
      // This will happen if an idempotency key is reused for a different payment profile ID
      val advanceRecordRequest = CreateAdvanceRecordRequest(
        legacyPaymentProfileId = 1234,
        legacyInformationNumber = "5678",
        prisonNumber = prisonNumber,
        prisonID = prisonId,
        amount = 10,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 1,
        reference = "REF",
        createdBy = "USER",
        status = AdvanceStatus.ACTIVE,
        legacyTransactionId = 123,
      )

      generalLedgerApi.stubPostTransaction(
        creditorSubAccountUuid = prisonerSubAccountId.toString(),
        debtorSubAccountUuid = prisonSubAccountId.toString(),
        returnUUID = UUID.randomUUID(),
        amount = advanceRecordRequest.amount,
        legacyTransactionId = advanceRecordRequest.legacyTransactionId.toString(),
      )

      webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus()
        .isCreated

      val differentPaymentProfileId = advanceRecordRequest.copy(legacyPaymentProfileId = 9999)

      val errorResponse = webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(differentPaymentProfileId)
        .exchange()
        .expectStatus()
        .isBadRequest.expectBody<ErrorResponse>().returnResult().responseBody!!

      assertThat(errorResponse.userMessage).contains("Could not find advance by legacy payment profile id")
    }

    @Test
    fun `should return 400 bad request when sent a malformed body`() {
      val jsonBody = """{ "bad": "json" }"""

      webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .header("Content-Type", "application/json")
        .bodyValue(jsonBody)
        .exchange()
        .expectStatus().isBadRequest
    }

    @Test
    fun `should return 403 forbidden when using the incorrect role`() {
      val advanceRecordRequest = CreateAdvanceRecordRequest(
        legacyPaymentProfileId = 1234,
        legacyInformationNumber = "5678",
        prisonNumber = prisonNumber,
        prisonID = prisonId,
        amount = 10,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 1,
        reference = "REF",
        createdBy = "USER",
        status = AdvanceStatus.ACTIVE,
      )

      webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus().isForbidden
    }

    @Test
    fun `should return 502 when general ledger return an error`() {
      val advanceRecordRequest = CreateAdvanceRecordRequest(
        legacyPaymentProfileId = 1234,
        legacyInformationNumber = "5678",
        prisonNumber = prisonNumber,
        prisonID = prisonId,
        amount = 10,
        createdOn = Instant.now(),
        repaymentStartDate = Instant.now(),
        repaymentAmount = 1,
        reference = "REF",
        createdBy = "USER",
        status = AdvanceStatus.ACTIVE,
        legacyTransactionId = 123,
      )

      generalLedgerApi.stubPostTransactionReturnsInternalServerError()

      webTestClient.post().uri("/advances")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(idempotencyKey))
        .bodyValue(advanceRecordRequest)
        .exchange()
        .expectStatus().isEqualTo(HttpStatus.BAD_GATEWAY_502)
        .expectBody<ErrorResponse>()

      generalLedgerApi.verify(1, postRequestedFor(urlPathMatching("/transactions")))
    }
  }

  @Nested
  inner class WriteOffAdvance {

    val prisonNumber = "A1234AA"
    val prisonId = "LEI"
    val prisonerSubAccountId: UUID = UUID.randomUUID()
    val prisonSubAccountId: UUID = UUID.randomUUID()
    val prisonParentAccountId: UUID = UUID.randomUUID()
    val prisonerParentAccountId: UUID = UUID.randomUUID()

    @Test
    fun `should return 201 when an advance has been successfully written off`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
      )

      val response = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(response.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)
      assertThat(response.updatedAt).isNotNull
      assertThat(response.id).isEqualTo(advanceCreated.id)
    }

    @Test
    fun `should refund a writtenOff advance`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      integrationTestHelpers.writeOffAdvance(
        advanceId = advanceCreated.id,
        amount = 50,
        writeOffTime = Instant.now(),
      )

      val advanceBalanceResponseBeforeRefund = integrationTestHelpers.getBalance(advanceCreated.id)
      assertThat(advanceBalanceResponseBeforeRefund.balanceOutstanding).isEqualTo(50)

      val refundWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 50,
        isReversal = true,
      )

      val advanceRecordResponse = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(refundWriteOffRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      val advanceBalanceResponseAfterRefund = integrationTestHelpers.getBalance(advanceCreated.id)

      assertThat(advanceBalanceResponseAfterRefund.balanceOutstanding).isEqualTo(100)
      assertThat(advanceRecordResponse.amount).isEqualTo(100L)
      assertThat(advanceRecordResponse.status).isEqualTo(AdvanceStatus.ACTIVE)
    }

    @Test
    fun `Should return 201 when the write off amount is less then the outstanding balance`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 2L,
      )

      val response = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(response.status).isEqualTo(AdvanceStatus.ACTIVE)
    }

    @Test
    fun `should change a written-off advance back to active when a write off is refunded`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      integrationTestHelpers.writeOffAdvance(
        advanceId = advanceCreated.id,
        amount = advanceCreated.amount,
        writeOffTime = Instant.now(),
      )

      val advanceBalanceAfterWriteOff = integrationTestHelpers.getBalance(advanceCreated.id)
      assertThat(advanceBalanceAfterWriteOff.balanceOutstanding).isEqualTo(0)
      assertThat(advanceBalanceAfterWriteOff.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)

      val advanceWriteOffRefundRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
        isReversal = true,
      )

      val advanceRecord = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRefundRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(advanceRecord.status).isEqualTo(AdvanceStatus.ACTIVE)
    }

    @Test
    fun `should change a repaid advance back to active when a write off is refunded`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      integrationTestHelpers.repayAdvance(
        advanceId = advanceCreated.id,
        repaymentAmount = advanceCreated.amount,
        prisonSubAccountId = prisonSubAccountId,
        prisonerSubAccountId = prisonerSubAccountId,
      )

      val advanceBalanceAfterWriteOff = integrationTestHelpers.getBalance(advanceCreated.id)
      assertThat(advanceBalanceAfterWriteOff.balanceOutstanding).isEqualTo(0)
      assertThat(advanceBalanceAfterWriteOff.status).isEqualTo(AdvanceStatus.REPAID)

      val advanceWriteOffRefundRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
        isReversal = true,
      )

      val advanceRecord = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRefundRequest)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(advanceRecord.status).isEqualTo(AdvanceStatus.ACTIVE)
    }

    @Test
    fun `Should post multiple partial write-off to an advance`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      val advanceWriteOffRequestOne = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 2,
      )

      val responseOne = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(advanceWriteOffRequestOne)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseOne.status).isEqualTo(AdvanceStatus.ACTIVE)

      val advanceWriteOffRequestTwo = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 8,
      )

      val responseTwo = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(advanceWriteOffRequestTwo)
        .exchange()
        .expectStatus()
        .isCreated
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseTwo.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)
    }

    @Test
    fun `Should return 201 when a write-off request with the same idempotency key is sent twice`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = advanceCreated.amount,
      )

      val idempotencyKey = UUID.randomUUID()

      repeat(2) {
        val response = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
          .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
          .headers(setIdempotencyKey(idempotencyKey))
          .bodyValue(advanceWriteOffRequest)
          .exchange()
          .expectStatus()
          .isCreated
          .expectBody<AdvanceRecordResponse>()
          .returnResult()
          .responseBody!!

        assertThat(response.status).isEqualTo(AdvanceStatus.WRITTEN_OFF)
        assertThat(response.updatedAt).isNotNull
        assertThat(response.id).isEqualTo(advanceCreated.id)
      }
    }

    @Test
    fun `Should return 400 when the write off amount is greater then the outstanding balance`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 11L,
      )

      val response = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(response.userMessage).isEqualTo("Write off amount should be less then or equal to the outstanding balance")
    }

    @ParameterizedTest
    @CsvSource(
      "REPAID",
      "WRITTEN_OFF",
    )
    fun `should return 400 if the advance is written off already`(advanceStatus: AdvanceStatus) {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "1234",
        amount = 10,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = advanceStatus,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
      )

      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
      )

      val error = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(error.status).isEqualTo(400)
      assertThat(error.userMessage).isEqualTo("Cannot write off an advance record that is not active")
    }

    @Test
    fun `should return 400 if the id is invalid`() {
      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
      )

      val error = webTestClient.post().uri("/advances/INVALID/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(error.status).isEqualTo(400)
      assertThat(error.userMessage).isEqualTo("Parameter 'advanceId' must be of type UUID")
    }

    @Test
    fun `should return 400 if the idempotencyKey is missing`() {
      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
      )

      val error = webTestClient.post().uri("/advances/${UUID.randomUUID()}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(error.status).isEqualTo(400)
      assertThat(error.developerMessage).isEqualTo("Required request header 'Idempotency-Key' for method parameter type UUID is not present")
    }

    @Test
    fun `should return 400 if the body is invalid`() {
      val error = webTestClient.post().uri("/advances/${UUID.randomUUID()}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue("{\"hello\": \"world\"}")
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(error.status).isEqualTo(400)
      assertThat(error.userMessage).contains("Validation failure: JSON parse error")
    }

    @Test
    fun `should return 400 if the writtenOff refund will make the advance balance greater than the advance amount`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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

      val refundWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 1,
        isReversal = true,
      )

      val errorResponse = webTestClient.post().uri("/advances/${advanceCreated.id}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .bodyValue(refundWriteOffRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(errorResponse.userMessage).contains("Write off refund can not make the balance greater than the initial advance amount")
    }

    @ParameterizedTest
    @CsvSource(
      "INVALID_ROLE",
      ROLE_PRISONER_FINANCE__ADVANCES__RO,
    )
    fun `should return 403 forbidden when using the incorrect role`(role: String) {
      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
      )
      webTestClient.post().uri("/advances/${UUID.randomUUID()}/write-off")
        .headers(setAuthorisation(roles = listOf(role)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus().isForbidden
    }

    @Test
    fun `should return 404 when the advance does not exist`() {
      val advanceWriteOffRequest = AdvanceWriteOffRequest(
        writeOffDateTime = Instant.now(),
        writtenOffBy = "TEST",
        writtenOffAmount = 10L,
      )
      val response = webTestClient.post().uri("/advances/${UUID.randomUUID()}/write-off")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .headers(setIdempotencyKey(UUID.randomUUID()))
        .header("Content-Type", "application/json")
        .bodyValue(advanceWriteOffRequest)
        .exchange()
        .expectStatus().isNotFound
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(response.status).isEqualTo(404)
      assertThat(response.userMessage).isEqualTo("Advance record not found")
    }
  }

  @Nested
  inner class UpdateAdvance {

    val prisonNumber = "A1234AA"
    val prisonId = "LEI"
    val prisonerSubAccountId: UUID = UUID.randomUUID()
    val prisonSubAccountId: UUID = UUID.randomUUID()
    val prisonParentAccountId: UUID = UUID.randomUUID()
    val prisonerParentAccountId: UUID = UUID.randomUUID()

    val expectedComment = "HELLO WORLD, goodbye"
    val expectedUpdateBy = "TEST"

    val updateRequest = AdvanceUpdateRequest(
      comment = expectedComment,
      updatedBy = expectedUpdateBy,
    )

    @Test
    fun `Should return 200 when updating advance record comment`() {
      val advanceCreated = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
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
        comment = "hello world",
      )

      val updatedResponse = webTestClient.post().uri("/advances/${advanceCreated.id}/update")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .header("Content-Type", "application/json")
        .bodyValue(updateRequest)
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<AdvanceRecordResponse>()
        .returnResult()
        .responseBody!!

      assertThat(updatedResponse.id).isEqualTo(advanceCreated.id)
      assertThat(updatedResponse.comment).isEqualTo(expectedComment)
      assertThat(updatedResponse.updatedBy).isEqualTo(expectedUpdateBy)
    }

    @Test
    fun `Should return 400 when updating advance record with bad request`() {
      val error = webTestClient.post().uri("/advances/${UUID.randomUUID()}/update")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .header("Content-Type", "application/json")
        .bodyValue("{\"hello\": \"world\"}")
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(error.status).isEqualTo(400)
      assertThat(error.userMessage).contains("Validation failure: JSON parse error")
    }

    @Test
    fun `Should return 400 when updating advance record with advanceId`() {
      val error = webTestClient.post().uri("/advances/abcde/update")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .header("Content-Type", "application/json")
        .bodyValue(updateRequest)
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(error.status).isEqualTo(400)
      assertThat(error.userMessage).contains("Parameter 'advanceId' must be of type UUID")
    }

    @Test
    fun `Should return 403 when the wrong role is used`() {
      webTestClient.post().uri("/advances/${UUID.randomUUID()}/update")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .header("Content-Type", "application/json")
        .bodyValue(updateRequest)
        .exchange()
        .expectStatus()
        .isForbidden
        .expectBody<ErrorResponse>()
    }

    @Test
    fun `Should return 404 when the advance record does not exist`() {
      webTestClient.post().uri("/advances/${UUID.randomUUID()}/update")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .header("Content-Type", "application/json")
        .bodyValue(updateRequest)
        .exchange()
        .expectStatus()
        .isNotFound
        .expectBody<ErrorResponse>()
    }
  }
}
