package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories

import org.springframework.data.domain.Page
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceRecordEntity
import org.springframework.data.domain.Pageable
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvancePaymentsAndWriteOffResponse
import java.util.UUID


interface AdvancePaymentsAndWriteOffRepository : JpaRepository<AdvanceRecordEntity, UUID> {

  @Query(
    value = """
      SELECT
        p.id as id,
        p.timestamp AS date,
        p.amount AS amount,
        'Repayment' AS description,
        p.created_by AS createdBy,
        ar.prison_id AS location
      FROM advance_record_payments p
      JOIN advance_records ar ON ar.advance_id = p.advance_record_id
      WHERE p.advance_record_id = :advanceId

      UNION ALL

      SELECT 
        w.id,
        w.created_at AS date,
        w.amount AS amount,
        'Write-off' AS description,
        w.created_by AS createdBy,
        ar.prison_id AS location
      FROM advance_write_off w
      JOIN advance_records ar ON ar.advance_id = w.advance_record_id
      WHERE w.advance_record_id = :advanceId
    """,
    countQuery = """
      SELECT 
        (SELECT COUNT(*) FROM advance_record_payments WHERE advance_record_id = :advanceId) +
        (SELECT COUNT(*) FROM advance_write_off WHERE advance_record_id = :advanceId)
    """,
    nativeQuery = true,
  )
  fun getPaymentsByAdvanceId(
    @Param("advanceId") advanceId: UUID,
    pageable: Pageable,
    ): Page<AdvancePaymentsAndWriteOffResponse>
}
