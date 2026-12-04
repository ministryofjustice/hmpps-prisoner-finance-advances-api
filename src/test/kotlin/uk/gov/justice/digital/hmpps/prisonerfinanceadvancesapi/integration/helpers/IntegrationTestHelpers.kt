package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.helpers

import jakarta.persistence.EntityManager
import jakarta.transaction.Transactional
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.http.HttpHeaders
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RW
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.IntegrationTestBase.Companion.setIdempotencyKey
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension.Companion.generalLedgerApi
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.HmppsAuthApiExtension
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceMigrationRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.AdvanceWriteOffRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRecordRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request.CreateAdvanceRepaymentRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceBalanceResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRecordResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRepaymentResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.PagedResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvancePaymentRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceRecordRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.AdvanceWriteOffRepository
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories.MigrationBalanceRepository
import uk.gov.justice.hmpps.test.kotlin.auth.JwtAuthorisationHelper
import java.time.Instant
import java.util.UUID
import kotlin.random.Random

@ExtendWith(GeneralLedgerApiExtension::class, HmppsAuthApiExtension::class)
@TestConfiguration
class IntegrationTestHelpers(
  @Autowired
  private val advanceRecordRepository: AdvanceRecordRepository,
  private val advancePaymentRepository: AdvancePaymentRepository,
  private val advanceWriteOffRepository: AdvanceWriteOffRepository,
  private val migrationBalanceRepository: MigrationBalanceRepository,
  private val jwtAuthHelper: JwtAuthorisationHelper,
) {

  internal fun setAuthorisation(
    username: String? = "AUTH_ADM",
    roles: List<String> = listOf(),
    scopes: List<String> = listOf("read"),
  ): (HttpHeaders) -> Unit = jwtAuthHelper.setAuthorisationHeader(username = username, scope = scopes, roles = roles)

  lateinit var webTestClient: WebTestClient

  fun setWebClient(webClient: WebTestClient) {
    webTestClient = webClient
  }

  @Autowired
  lateinit var entityManager: EntityManager

  fun stubGetSubAccounts(
    prisonId: String,
    prisonNumber: String,
    prisonerSubAccountId: UUID,
    prisonSubAccountId: UUID,
    prisonerParentAccountId: UUID,
    prisonParentAccountId: UUID,
  ) {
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

  fun writeOffAdvance(
    advanceId: UUID,
    amount: Long,
    writeOffTime: Instant = Instant.now(),
  ) {
    val advanceWriteOffRequest = AdvanceWriteOffRequest(
      writeOffDateTime = writeOffTime,
      writtenOffBy = "TEST",
      writtenOffAmount = amount,
    )

    webTestClient.post().uri("/advances/$advanceId/write-off")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .bodyValue(advanceWriteOffRequest)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRecordResponse>()
      .returnResult()
      .responseBody!!
  }

  fun getAdvances(
    prisonNumber: String,
  ): PagedResponse<AdvanceRecordResponse> = webTestClient.get().uri("/advances/$prisonNumber")
    .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
    .exchange()
    .expectStatus()
    .isOk
    .expectBody<PagedResponse<AdvanceRecordResponse>>()
    .returnResult()
    .responseBody!!

  fun createAdvance(
    prisonNumber: String,
    legacyPaymentProfileId: Long = 1234,
    legacyInformationNumber: String = "5678",
    amount: Long,
    prisonId: String,
    repaymentAmount: Long,
    status: AdvanceStatus = AdvanceStatus.ACTIVE,
    prisonerSubAccountId: UUID,
    prisonSubAccountId: UUID,
    prisonParentAccountId: UUID,
    prisonerParentAccountId: UUID,
    createdOn: Instant = Instant.now(),
    repaymentStartDate: Instant = Instant.now(),
    comment: String? = null,
  ): AdvanceRecordResponse {
    val advanceRecordRequest = CreateAdvanceRecordRequest(
      legacyPaymentProfileId = legacyPaymentProfileId,
      legacyInformationNumber = legacyInformationNumber,
      prisonNumber = prisonNumber,
      prisonID = prisonId,
      amount = amount,
      createdOn = createdOn,
      repaymentStartDate = repaymentStartDate,
      repaymentAmount = repaymentAmount,
      reference = "REF",
      createdBy = "USER",
      status = status,
      comment = comment,
    )

    stubGetSubAccounts(
      prisonId = prisonId,
      prisonNumber = prisonNumber,
      prisonerSubAccountId = prisonerSubAccountId,
      prisonSubAccountId = prisonSubAccountId,
      prisonerParentAccountId = prisonerParentAccountId,
      prisonParentAccountId = prisonParentAccountId,
    )

    generalLedgerApi.stubPostTransaction(
      creditorSubAccountUuid = prisonerSubAccountId.toString(),
      debtorSubAccountUuid = prisonSubAccountId.toString(),
      reference = advanceRecordRequest.reference,
      returnUUID = UUID.randomUUID(),
      amount = advanceRecordRequest.amount,
      legacyTransactionId = advanceRecordRequest.legacyTransactionId?.toString(),
    )

    val responseBody = webTestClient.post().uri("/advances")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(advanceRecordRequest)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRecordResponse>()
      .returnResult()
      .responseBody!!

    return responseBody
  }

  fun migrateAdvance(
    prisonNumber: String,
    legacyPaymentProfileId: Long = 1234,
    legacyInformationNumber: String = "5678",
    amount: Long,
    prisonId: String,
    repaymentAmount: Long,
    status: AdvanceStatus = AdvanceStatus.ACTIVE,
    createdOn: Instant = Instant.now(),
    repaymentStartDate: Instant = Instant.now(),
    amountOutstanding: Long,
    migrationTimestamp: Instant,
    comment: String? = null,
  ): AdvanceRecordResponse {
    val advanceMigrationRequest = AdvanceMigrationRequest(
      legacyPaymentProfileId = legacyPaymentProfileId,
      legacyInformationNumber = legacyInformationNumber,
      prisonNumber = prisonNumber,
      prisonID = prisonId,
      amountIssued = amount,
      createdOn = createdOn,
      repaymentStartDate = repaymentStartDate,
      repaymentAmount = repaymentAmount,
      reference = "REF",
      createdBy = "USER",
      status = status,
      amountOutstanding = amountOutstanding,
      migrationTimestamp = migrationTimestamp,
      comment = comment,
      legacyTransactionId = null,
    )

    val responseBody = webTestClient.post().uri("/migrate/advances")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(advanceMigrationRequest)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRecordResponse>()
      .returnResult()
      .responseBody!!

    return responseBody
  }

  fun repayAdvance(advanceId: UUID, repaymentAmount: Long, prisonSubAccountId: UUID, prisonerSubAccountId: UUID): AdvanceRepaymentResponse {
    val request = CreateAdvanceRepaymentRequest(
      amount = repaymentAmount,
      legacyTransactionId = Random.nextLong(),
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

    val response = webTestClient.post().uri("/advances/$advanceId/repay")
      .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
      .headers(setIdempotencyKey(UUID.randomUUID()))
      .bodyValue(request)
      .exchange()
      .expectStatus()
      .isCreated
      .expectBody<AdvanceRepaymentResponse>()
      .returnResult()
      .responseBody!!

    return response
  }

  fun getBalance(advanceId: UUID): AdvanceBalanceResponse = webTestClient.get().uri("/advances/$advanceId/balance")
    .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
    .exchange()
    .expectStatus()
    .isOk
    .expectBody<AdvanceBalanceResponse>()
    .returnResult()
    .responseBody!!

  @Transactional
  fun clearDB() {
    entityManager.clear()
    entityManager.flush()
    migrationBalanceRepository.deleteAll()
    advanceWriteOffRepository.deleteAll()
    advancePaymentRepository.deleteAll()
    advanceRecordRepository.deleteAll()
  }
}
