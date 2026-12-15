package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RO
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.config.ROLE_PRISONER_FINANCE__ADVANCES__RW
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.GeneralLedgerApiExtension.Companion.generalLedgerApi
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.wiremock.HmppsAuthApiExtension.Companion.hmppsAuth
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.PostingType
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvancePrisonerRepaymentResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvanceRecordResponse
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.PagedResponse
import uk.gov.justice.hmpps.kotlin.common.ErrorResponse
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class GetAdvancesTest : IntegrationTestBase() {

  val prisonerParentAccountId = UUID.randomUUID()
  val prisonerSubAccountId = UUID.randomUUID()

  val prisonParentAccountId = UUID.randomUUID()
  val prisonSubAccountId = UUID.randomUUID()
  val prisonNumber = "X1234AB"
  val prisonId = "LEI"

  @BeforeEach
  fun setUp() {
    this.integrationTestHelpers.clearDB()
    hmppsAuth.stubGrantToken()
    generalLedgerApi.resetAll()
  }

  @Nested
  inner class GetAdvances {
    @Test
    fun `should get all advances for prisonNumber`() {
      repeat(10) { i ->
        integrationTestHelpers.createAdvance(
          prisonNumber = prisonNumber,
          legacyPaymentProfileId = i.toLong(),
          legacyInformationNumber = i.toString(),
          amount = i.toLong(),
          prisonId = prisonId,
          repaymentAmount = 5,
          status = AdvanceStatus.ACTIVE,
          prisonerSubAccountId = prisonerSubAccountId,
          prisonSubAccountId = prisonSubAccountId,
          prisonParentAccountId = prisonParentAccountId,
          prisonerParentAccountId = prisonerParentAccountId,
        )
      }

      val response = webTestClient.get().uri("/advances/$prisonNumber")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvanceRecordResponse>>()
        .returnResult()
        .responseBody!!

      assertThat(response.content).hasSize(10)
      val firstAdvance = response.content.first()

      assertThat(firstAdvance.prisonNumber).isEqualTo(prisonNumber)
      assertThat(firstAdvance.prisonID).isEqualTo(prisonId)
      assertThat(firstAdvance.legacyPaymentProfileId).isEqualTo(9)
      assertThat(firstAdvance.legacyInformationNumber).isEqualTo("9")
      assertThat(firstAdvance.status).isEqualTo(AdvanceStatus.ACTIVE)
      assertThat(firstAdvance.amount).isEqualTo(9)
      assertThat(firstAdvance.repaymentAmount).isEqualTo(5)

      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(10)
    }

    @Test
    fun `should get no advances for prisonNumber when there are none`() {
      val response = webTestClient.get().uri("/advances/$prisonNumber")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvanceRecordResponse>>()
        .returnResult()
        .responseBody!!

      assertThat(response.content).hasSize(0)

      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(0)
      assertThat(response.totalElements).isEqualTo(0)
    }

    @Test
    fun `should return 400 BAD REQUEST when page number is invalid`() {
      val responseBody = webTestClient.get().uri("/advances/$prisonNumber?pageNumber=ABC")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.userMessage).isEqualTo("Parameter 'pageNumber' must be of type int")
    }

    @Test
    fun `should return 400 BAD REQUEST when page size is invalid`() {
      val responseBody = webTestClient.get().uri("/advances/$prisonNumber?pageSize=ABC")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.userMessage).isEqualTo("Parameter 'pageSize' must be of type int")
    }

    @Test
    fun `should return 400 BAD REQUEST when prison number is invalid`() {
      val invalidPrisonNumber = "A123 45BC"

      webTestClient.get().uri("/advances/$invalidPrisonNumber")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
    }

    @Test
    fun `should return 400 BAD REQUEST when requesting a page that doesnt exist`() {
      repeat(25) { i ->
        integrationTestHelpers.createAdvance(
          prisonNumber = prisonNumber,
          legacyPaymentProfileId = i.toLong(),
          legacyInformationNumber = i.toString(),
          amount = i.toLong(),
          prisonId = prisonId,
          repaymentAmount = 5,
          status = AdvanceStatus.ACTIVE,
          prisonerSubAccountId = prisonerSubAccountId,
          prisonSubAccountId = prisonSubAccountId,
          prisonerParentAccountId = prisonerParentAccountId,
          prisonParentAccountId = prisonParentAccountId,
        )
      }

      val responseBody = webTestClient.get().uri("/advances/$prisonNumber?pageNumber=2&pageSize=25")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.userMessage).isEqualTo("Page requested is out of range")
    }

    @Test
    fun `should get second page of results of advances for prison number`() {
      repeat(25) { i ->
        integrationTestHelpers.createAdvance(
          prisonNumber = prisonNumber,
          legacyPaymentProfileId = i.toLong(),
          legacyInformationNumber = i.toString(),
          amount = i.toLong(),
          prisonId = prisonId,
          repaymentAmount = 5,
          status = AdvanceStatus.ACTIVE,
          prisonerSubAccountId = prisonerSubAccountId,
          prisonSubAccountId = prisonSubAccountId,
          prisonParentAccountId = prisonParentAccountId,
          prisonerParentAccountId = prisonerParentAccountId,
        )
      }

      val responseBody = webTestClient.get().uri("/advances/$prisonNumber?pageSize=24&pageNumber=2")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvanceRecordResponse>>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.content).hasSize(1)
      assertThat(responseBody.totalElements).isEqualTo(25)
      assertThat(responseBody.totalPages).isEqualTo(2)
      assertThat(responseBody.pageNumber).isEqualTo(2)
    }

    @Test
    fun `should return 403 forbidden when user does not have the correct role`() {
      webTestClient.get().uri("/advances/$prisonNumber")
        .headers(setAuthorisation(roles = listOf("INVALID_ROLE")))
        .exchange()
        .expectStatus()
        .isForbidden
    }
  }

  @Nested
  inner class GetAdvancePayments {

    lateinit var advance: AdvanceRecordResponse

    fun createAdvanceWithRepayments(numsOfPayments: Int = 24) {
      advance = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "3333",
        amount = 100,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = AdvanceStatus.ACTIVE,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
      )

      repeat(numsOfPayments) {
        integrationTestHelpers.repayAdvance(
          advanceId = advance.id,
          repaymentAmount = 1,
          prisonSubAccountId = prisonSubAccountId,
          prisonerSubAccountId = prisonerSubAccountId,
        )
      }
    }

    @Test
    fun `should get only the credit to prisoner for advance when there no payments or write-offs`() {
      advance = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "3333",
        amount = 100,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = AdvanceStatus.ACTIVE,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
        createdBy = "TEST",
      )

      val response = webTestClient.get().uri("/advances/${advance.id}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      assertThat(response.content).hasSize(1)

      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(1)

      val creditToPrisoner = response.content.first()
      assertThat(creditToPrisoner.id).isNotNull()
      assertThat(creditToPrisoner.advanceId).isEqualTo(advance.id)
      assertThat(creditToPrisoner.amount).isEqualTo(advance.amount)
      assertThat(creditToPrisoner.location).isEqualTo("LEI")
      assertThat(creditToPrisoner.createdAt.truncatedTo(ChronoUnit.MILLIS))
        .isEqualTo(advance.createdOn.truncatedTo(ChronoUnit.MILLIS))
      assertThat(creditToPrisoner.createdBy).isEqualTo(advance.createdBy)
      assertThat(creditToPrisoner.description).isEqualTo("Advance credit")
      assertThat(creditToPrisoner.postingType).isEqualTo(PostingType.CR)
    }

    @Test
    fun `should get all advance repayments for an advance`() {
      val numsOfPayments = 24
      createAdvanceWithRepayments(numsOfPayments)

      val response = webTestClient.get().uri("/advances/${advance.id}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      // num of payments + initial Advance credit
      val totalNumsOfPayments = numsOfPayments + 1
      assertThat(response.content).hasSize(totalNumsOfPayments)
      val advancePaymentToPrisoner = response.content.last()

      assertThat(advancePaymentToPrisoner.advanceId).isEqualTo(advance.id)
      assertThat(advancePaymentToPrisoner.amount).isEqualTo(advance.amount)
      assertThat(advancePaymentToPrisoner.createdBy).isEqualTo("TEST")
      assertThat(advancePaymentToPrisoner.description).isEqualTo("Advance credit")
      assertThat(advancePaymentToPrisoner.postingType).isEqualTo(PostingType.CR)

      for (i in 0..<numsOfPayments) {
        assertThat(response.content[i].advanceId).isEqualTo(advance.id)
        assertThat(response.content[i].amount).isEqualTo(1)
        assertThat(response.content[i].createdBy).isEqualTo("TEST")
        assertThat(response.content[i].description).isEqualTo("Payment")
        assertThat(response.content[i].postingType).isEqualTo(PostingType.DR)
      }

      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(totalNumsOfPayments.toLong())
    }

    @Test
    fun `should get all advance reversal payments for an advance`() {
      advance = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "3333",
        amount = 100,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = AdvanceStatus.ACTIVE,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
      )

      integrationTestHelpers.repayAdvance(
        advanceId = advance.id,
        repaymentAmount = 10,
        prisonSubAccountId = prisonSubAccountId,
        prisonerSubAccountId = prisonerSubAccountId,
      )

      val numOfReversals = 10
      repeat(numOfReversals) {
        integrationTestHelpers.repayAdvance(
          advanceId = advance.id,
          repaymentAmount = 1,
          prisonSubAccountId = prisonSubAccountId,
          prisonerSubAccountId = prisonerSubAccountId,
          isReversal = true,
        )
      }

      val response = webTestClient.get().uri("/advances/${advance.id}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      // reversals + 1 payment + 1 credit
      val totalNumOfPayments = numOfReversals + 2
      assertThat(response.content).hasSize(totalNumOfPayments)
      val advancePaymentToPrisoner = response.content.last()
      val advanceRepayment = response.content[response.content.size - 2]

      assertThat(advancePaymentToPrisoner.advanceId).isEqualTo(advance.id)
      assertThat(advancePaymentToPrisoner.amount).isEqualTo(advance.amount)
      assertThat(advancePaymentToPrisoner.createdBy).isEqualTo("TEST")
      assertThat(advancePaymentToPrisoner.description).isEqualTo("Advance credit")
      assertThat(advancePaymentToPrisoner.postingType).isEqualTo(PostingType.CR)


      assertThat(advanceRepayment.advanceId).isEqualTo(advance.id)
      assertThat(advanceRepayment.amount).isEqualTo(10)
      assertThat(advanceRepayment.createdBy).isEqualTo("TEST")
      assertThat(advanceRepayment.description).isEqualTo("Payment")
      assertThat(advanceRepayment.postingType).isEqualTo(PostingType.DR)


      for (i in 0..<numOfReversals) {
        assertThat(response.content[i].advanceId).isEqualTo(advance.id)
        assertThat(response.content[i].amount).isEqualTo(1)
        assertThat(response.content[i].createdBy).isEqualTo("TEST")
        assertThat(response.content[i].description).isEqualTo("Reversal payment")
        assertThat(response.content[i].postingType).isEqualTo(PostingType.CR)
      }
      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(totalNumOfPayments.toLong())
    }

    @Test
    fun `should get all advance write-offs for an advance`() {
      advance = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "3333",
        amount = 100,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = AdvanceStatus.ACTIVE,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
        createdBy = "TEST",
      )

      val numOfWriteOffs = 10
      repeat(numOfWriteOffs) {
        integrationTestHelpers.writeOffAdvance(
          advanceId = advance.id,
          amount = 10,
          writeOffTime = Instant.now(),
        )
      }

      val response = webTestClient.get().uri("/advances/${advance.id}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      // writeOff + initial advance payment
      val totalNumOfPayments = numOfWriteOffs + 1
      assertThat(response.content).hasSize(totalNumOfPayments)
      val advancePaymentToPrisoner = response.content.last()

      assertThat(advancePaymentToPrisoner.advanceId).isEqualTo(advance.id)
      assertThat(advancePaymentToPrisoner.amount).isEqualTo(advance.amount)
      assertThat(advancePaymentToPrisoner.createdBy).isEqualTo("TEST")
      assertThat(advancePaymentToPrisoner.description).isEqualTo("Advance credit")
      assertThat(advancePaymentToPrisoner.postingType).isEqualTo(PostingType.CR)


      for (i in 0..<numOfWriteOffs) {
        assertThat(response.content[i].advanceId).isEqualTo(advance.id)
        assertThat(response.content[i].amount).isEqualTo(10)
        assertThat(response.content[i].createdBy).isEqualTo("TEST")
        assertThat(response.content[i].description).isEqualTo("Written off")
        assertThat(response.content[i].postingType).isEqualTo(PostingType.DR)
      }
      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(totalNumOfPayments.toLong())
    }

    @Test
    fun `should get all advance reversal write-offs for an advance`() {
      advance = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "3333",
        amount = 100,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = AdvanceStatus.ACTIVE,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
        createdBy = "TEST",
      )
      integrationTestHelpers.writeOffAdvance(
        advanceId = advance.id,
        amount = 10,
        writeOffTime = Instant.now(),
      )

      val numsOfWriteOffReversals = 10
      repeat(numsOfWriteOffReversals) {
        integrationTestHelpers.writeOffAdvance(
          advanceId = advance.id,
          amount = 1,
          writeOffTime = Instant.now(),
          isReversal = true,
        )
      }

      val response = webTestClient.get().uri("/advances/${advance.id}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      // 10 reversal write-off + 1 write-off + 1 initial advance credit
      val totalNumOfPayments = numsOfWriteOffReversals + 2
      assertThat(response.content).hasSize(totalNumOfPayments)
      val advancePaymentToPrisoner = response.content.last()
      val advanceWriteOff = response.content[response.content.size - 2]

      assertThat(advancePaymentToPrisoner.advanceId).isEqualTo(advance.id)
      assertThat(advancePaymentToPrisoner.amount).isEqualTo(advance.amount)
      assertThat(advancePaymentToPrisoner.createdBy).isEqualTo("TEST")
      assertThat(advancePaymentToPrisoner.description).isEqualTo("Advance credit")
      assertThat(advancePaymentToPrisoner.postingType).isEqualTo(PostingType.CR)


      assertThat(advanceWriteOff.advanceId).isEqualTo(advance.id)
      assertThat(advanceWriteOff.amount).isEqualTo(10)
      assertThat(advanceWriteOff.createdBy).isEqualTo("TEST")
      assertThat(advanceWriteOff.description).isEqualTo("Written off")
      assertThat(advanceWriteOff.postingType).isEqualTo(PostingType.DR)

      for (i in 0..<numsOfWriteOffReversals) {
        assertThat(response.content[i].advanceId).isEqualTo(advance.id)
        assertThat(response.content[i].amount).isEqualTo(1)
        assertThat(response.content[i].createdBy).isEqualTo("TEST")
        assertThat(response.content[i].description).isEqualTo("Reversal written off")
        assertThat(response.content[i].postingType).isEqualTo(PostingType.CR)
      }
      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(totalNumOfPayments.toLong())
    }

    @Test
    fun `should get all repayments, write-off, payment reversal, and write-off reversal for an advance`() {
      advance = integrationTestHelpers.createAdvance(
        prisonNumber = prisonNumber,
        legacyPaymentProfileId = 123,
        legacyInformationNumber = "3333",
        amount = 100,
        prisonId = prisonId,
        repaymentAmount = 5,
        status = AdvanceStatus.ACTIVE,
        prisonerSubAccountId = prisonerSubAccountId,
        prisonSubAccountId = prisonSubAccountId,
        prisonParentAccountId = prisonParentAccountId,
        prisonerParentAccountId = prisonerParentAccountId,
      )

      // repayment
      integrationTestHelpers.repayAdvance(
        advanceId = advance.id,
        repaymentAmount = 10,
        prisonSubAccountId = prisonSubAccountId,
        prisonerSubAccountId = prisonerSubAccountId,
      )
      // reverse repayment
      integrationTestHelpers.repayAdvance(
        advanceId = advance.id,
        repaymentAmount = 10,
        prisonSubAccountId = prisonSubAccountId,
        prisonerSubAccountId = prisonerSubAccountId,
        isReversal = true,
      )

      // write-off
      integrationTestHelpers.writeOffAdvance(
        advanceId = advance.id,
        amount = 5,
        writeOffTime = Instant.now(),
      )

      // reverse write-off
      integrationTestHelpers.writeOffAdvance(
        advanceId = advance.id,
        amount = 5,
        writeOffTime = Instant.now(),
        isReversal = true,
      )

      val response = webTestClient.get().uri("/advances/${advance.id}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RO)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      val totalNumOfPayments = 5
      assertThat(response.content).hasSize(totalNumOfPayments)

      // Reversal of write-off
      assertThat(response.content[0].advanceId).isEqualTo(advance.id)
      assertThat(response.content[0].amount).isEqualTo(5)
      assertThat(response.content[0].createdBy).isEqualTo("TEST")
      assertThat(response.content[0].description).isEqualTo("Reversal written off")
      assertThat(response.content[0].postingType).isEqualTo(PostingType.CR)


      // Write-off
      assertThat(response.content[1].advanceId).isEqualTo(advance.id)
      assertThat(response.content[1].amount).isEqualTo(5)
      assertThat(response.content[1].createdBy).isEqualTo("TEST")
      assertThat(response.content[1].description).isEqualTo("Written off")
      assertThat(response.content[1].postingType).isEqualTo(PostingType.DR)


      // Reversal of repayment
      assertThat(response.content[2].advanceId).isEqualTo(advance.id)
      assertThat(response.content[2].amount).isEqualTo(10)
      assertThat(response.content[2].createdBy).isEqualTo("TEST")
      assertThat(response.content[2].description).isEqualTo("Reversal payment")
      assertThat(response.content[2].postingType).isEqualTo(PostingType.CR)


      // Repayment
      assertThat(response.content[3].advanceId).isEqualTo(advance.id)
      assertThat(response.content[3].amount).isEqualTo(10)
      assertThat(response.content[3].createdBy).isEqualTo("TEST")
      assertThat(response.content[3].description).isEqualTo("Payment")
      assertThat(response.content[3].postingType).isEqualTo(PostingType.DR)


      // Initial credit to prisoner
      assertThat(response.content[4].advanceId).isEqualTo(advance.id)
      assertThat(response.content[4].amount).isEqualTo(advance.amount)
      assertThat(response.content[4].createdBy).isEqualTo("TEST")
      assertThat(response.content[4].description).isEqualTo("Advance credit")
      assertThat(response.content[4].postingType).isEqualTo(PostingType.CR)


      assertThat(response.pageNumber).isEqualTo(1)
      assertThat(response.totalPages).isEqualTo(1)
      assertThat(response.totalElements).isEqualTo(totalNumOfPayments.toLong())
    }

    @Test
    fun `should get second page of results of repayments for advance`() {
      createAdvanceWithRepayments()

      val responseBody = webTestClient.get().uri("/advances/${advance.id}/repayments?pageSize=24&pageNumber=2")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isOk
        .expectBody<PagedResponse<AdvancePrisonerRepaymentResponse>>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.content).hasSize(1)
      assertThat(responseBody.totalElements).isEqualTo(25)
      assertThat(responseBody.totalPages).isEqualTo(2)
      assertThat(responseBody.pageNumber).isEqualTo(2)
    }

    @Test
    fun `should return 400 BAD REQUEST when page number is invalid`() {
      val responseBody = webTestClient.get().uri("/advances/${UUID.randomUUID()}/repayments?pageNumber=ABC")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.userMessage).isEqualTo("Parameter 'pageNumber' must be of type int")
    }

    @Test
    fun `should return 400 BAD REQUEST when page size is invalid`() {
      val responseBody = webTestClient.get().uri("/advances/${UUID.randomUUID()}/repayments?pageSize=ABC")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.userMessage).isEqualTo("Parameter 'pageSize' must be of type int")
    }

    @Test
    fun `should return 400 BAD REQUEST when advanceId is invalid`() {
      webTestClient.get().uri("/advances/INVALID/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
    }

    @Test
    fun `should return 400 BAD REQUEST when requesting a page that doesnt exist`() {
      createAdvanceWithRepayments()

      val responseBody = webTestClient.get().uri("/advances/${advance.id}/repayments?pageNumber=99")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isBadRequest
        .expectBody<ErrorResponse>()
        .returnResult()
        .responseBody!!

      assertThat(responseBody.userMessage).isEqualTo("Page requested is out of range")
    }

    @Test
    fun `should return 403 forbidden when user does not have the correct role`() {
      webTestClient.get().uri("/advances/${UUID.randomUUID()}/repayments")
        .headers(setAuthorisation(roles = listOf("INVALID_ROLE")))
        .exchange()
        .expectStatus()
        .isForbidden
    }

    @Test
    fun `should return 404 when the advance does not exist`() {
      webTestClient.get().uri("/advances/${UUID.randomUUID()}/repayments")
        .headers(setAuthorisation(roles = listOf(ROLE_PRISONER_FINANCE__ADVANCES__RW)))
        .exchange()
        .expectStatus()
        .isNotFound
        .expectBody<ErrorResponse>()
    }
  }
}
