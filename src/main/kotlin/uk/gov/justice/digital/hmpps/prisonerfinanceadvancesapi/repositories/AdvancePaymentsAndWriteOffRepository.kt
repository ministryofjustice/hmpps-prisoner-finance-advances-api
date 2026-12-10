package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.repositories

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.entities.AdvanceRecordEntity
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses.AdvancePrisonerRepaymentResponse
import java.util.UUID

interface AdvancePaymentsAndWriteOffRepository : JpaRepository<AdvanceRecordEntity, UUID> {

  companion object {
    val prisonerRepaymentsSort = Sort.by(
      Sort.Order.desc("createdAt"),
      Sort.Order.desc("id"),
    )
  }

  @Query(
    value = """
      SELECT
        p.id as id,
        p.advance_record_id as advance_id,
        p.timestamp AS createdAt,
        p.amount AS amount,
        case when 
            -- Advance Credit to prisoner is only possible if it's the first payment and it's not a migration
            abm.id is null and
            p.posting_type = 'CR' and 
            ROW_NUMBER() over (order by p.timestamp) = 1
            then 'Advance credit'
            when p.posting_type = 'CR' then 'Reversal payment'
            else 'Payment' end
          AS description,
        p.created_by AS createdBy,
        ar.prison_id AS location
      FROM advance_record_payments p
      JOIN advance_records ar ON ar.advance_id = p.advance_record_id
      LEFT JOIN advance_balance_migrations abm on abm.advance_record_id = ar.advance_id
      WHERE p.advance_record_id = :advanceId

      UNION ALL

      SELECT 
        w.id,
        w.advance_record_id as advance_id,
        w.created_at AS createdAt,
        w.amount AS amount,
        case when w.posting_type = 'DR' then 'Written off' else 'Reversal written off' end AS description,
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
  ): Page<AdvancePrisonerRepaymentResponse>
}
