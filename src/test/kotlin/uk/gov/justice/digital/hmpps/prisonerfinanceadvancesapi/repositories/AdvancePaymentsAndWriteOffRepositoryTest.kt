package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.context.annotation.Import
import org.springframework.data.domain.PageRequest
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.integration.ContainersConfig
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.PostingType
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceBalanceMigrationEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvancePaymentEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceRecordEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceWriteOffEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums.AdvanceStatus
import java.time.Instant
import java.util.UUID

@Import(ContainersConfig::class)
@DataJpaTest
class AdvancePaymentsAndWriteOffRepositoryTest(
  @Autowired val advanceBalanceMigrationRepository: MigrationBalanceRepository,
  @Autowired val advancePaymentRepository: AdvancePaymentRepository,
  @Autowired val advanceWriteOffRepository: AdvanceWriteOffRepository,
  @Autowired val advanceRecordRepository: AdvanceRecordRepository,
  @Autowired val advancePaymentsAndWriteOffRepository: AdvancePaymentsAndWriteOffRepository,
) {

  val advanceEntity = AdvanceRecordEntity(
    legacyPaymentProfileId = 123,
    legacyInformationNumber = "123",
    prisonNumber = "AB123XD",
    prisonID = "LEI",
    amount = 123,
    createdOn = Instant.now(),
    repaymentStartDate = Instant.now(),
    repaymentAmount = 1,
    reference = "TEST",
    comment = "TESt",
    createdBy = "TEST",
    updatedAt = null,
    status = AdvanceStatus.ACTIVE,
    updatedBy = null,
  )

  val advanceMigrationEntity = AdvanceBalanceMigrationEntity(
    advanceRecord = advanceEntity,
    amountOutstanding = 10,
    timestamp = Instant.now(),
  )

  val pageable = PageRequest.of(
    0,
    10,
    AdvancePaymentsAndWriteOffRepository.prisonerRepaymentsSort,
  )

  private fun createRepaymentEntity(timestamp: Instant, postingType: PostingType = PostingType.DR, amount: Long = 1) = AdvancePaymentEntity(
    advanceRecord = advanceEntity,
    transactionId = UUID.randomUUID(),
    prisonerPostingType = postingType,
    amount = amount,
    timestamp = timestamp,
    createdBy = "TEST",
    idempotencyKey = UUID.randomUUID(),
  )

  private fun createWriteOffEntity(timestamp: Instant, postingType: PostingType = PostingType.DR) = AdvanceWriteOffEntity(
    advanceRecordId = advanceEntity.id,
    createdAt = timestamp,
    writeOffAccountPostingType = postingType,
    amount = 234,
    createdBy = "TEST",
    idempotencyKey = UUID.randomUUID(),
  )

  @BeforeEach
  fun setup() {
    advanceBalanceMigrationRepository.deleteAll()
    advancePaymentRepository.deleteAll()
    advanceRecordRepository.deleteAll()
    advanceRecordRepository.saveAndFlush(advanceEntity)
  }

  @Test
  fun `should return no records when there aren't any`() {
    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(UUID.randomUUID(), pageable)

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

    advancePaymentRepository.saveAllAndFlush(listOf(oldestPayment, newestPayment, newerPayment))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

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

    advanceWriteOffRepository.saveAllAndFlush(listOf(newerWriteOff, oldestWriteOff, newestWriteOff))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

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

    advanceWriteOffRepository.saveAllAndFlush(listOf(older, newest))
    advancePaymentRepository.saveAllAndFlush(listOf(oldest, newer))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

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

    advanceWriteOffRepository.saveAllAndFlush(listOf(writeOff))
    advancePaymentRepository.saveAllAndFlush(listOf(payment))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

    assertThat(response.content).hasSize(2)
    assertThat(response.totalPages).isEqualTo(1)
    assertThat(response.totalElements).isEqualTo(2)

    val lowestId = listOf(payment.id, writeOff.id).minOf { it.toString() }
    val higherId = listOf(payment.id, writeOff.id).maxOf { it.toString() }

    assertThat(response.content[0].id.toString()).isEqualTo(higherId)
    assertThat(response.content[1].id.toString()).isEqualTo(lowestId)
  }

  @Test
  fun `should return second page`() {
    repeat(11) {
      val payment = createRepaymentEntity(Instant.now())
      advancePaymentRepository.saveAndFlush(payment)
    }

    val secondPageRequest = PageRequest.of(
      1,
      10,
      AdvancePaymentsAndWriteOffRepository.prisonerRepaymentsSort,
    )

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, secondPageRequest)

    assertThat(response.content).hasSize(1)
    assertThat(response.totalPages).isEqualTo(2)
    assertThat(response.totalElements).isEqualTo(11)
  }

  @ParameterizedTest
  @CsvSource(
    "DR, Written off",
    "CR, Reversal written off",
  )
  fun `Should return correct write-off description`(postingType: PostingType, expectedDescription: String) {
    val now = Instant.now()
    val writeOff = createWriteOffEntity(now, postingType)

    advanceWriteOffRepository.saveAndFlush(writeOff)

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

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

  @Test
  fun `should return correct advance credit to prisoner description when the advance is not a migration`() {
    val now = Instant.now()
    val firstCreditToPrisoner = createRepaymentEntity(now, PostingType.CR, advanceEntity.amount)

    advancePaymentRepository.saveAllAndFlush(listOf(firstCreditToPrisoner))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

    assertThat(response.content[0].description).isEqualTo("Advance credit")
  }

  @Test
  fun `should return correct advance reversal to prisoner description when the advance is a migration`() {
    val now = Instant.now()
    val firstCreditToPrisoner = createRepaymentEntity(now, PostingType.CR, advanceEntity.amount)

    advanceBalanceMigrationRepository.saveAndFlush(advanceMigrationEntity)
    advancePaymentRepository.saveAllAndFlush(listOf(firstCreditToPrisoner))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

    assertThat(response.content[0].description).isEqualTo("Reversal payment")
  }

  @Test
  fun `should return correct advance reversal to prisoner description in between payments`() {
    val now = Instant.now()
    val firstCreditToPrisoner = createRepaymentEntity(now, PostingType.CR, advanceEntity.amount)
    val reversalToPrisoner = createRepaymentEntity(now.plusSeconds(10), PostingType.CR, advanceEntity.amount)

    advancePaymentRepository.saveAllAndFlush(listOf(firstCreditToPrisoner, reversalToPrisoner))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

    assertThat(response.content[0].description).isEqualTo("Reversal payment")
    assertThat(response.content[1].description).isEqualTo("Advance credit")
  }

  @Test
  fun `should return correct advance repayments to prisoner description in between payments`() {
    val now = Instant.now()
    val firstCreditToPrisoner = createRepaymentEntity(now, PostingType.CR, advanceEntity.amount)
    val reversalToPrisoner = createRepaymentEntity(now.plusSeconds(10), PostingType.DR, advanceEntity.amount)

    advancePaymentRepository.saveAllAndFlush(listOf(firstCreditToPrisoner, reversalToPrisoner))

    val response = advancePaymentsAndWriteOffRepository.getPaymentsByAdvanceId(advanceEntity.id, pageable)

    assertThat(response.content[0].description).isEqualTo("Payment")
    assertThat(response.content[1].description).isEqualTo("Advance credit")
  }
}
