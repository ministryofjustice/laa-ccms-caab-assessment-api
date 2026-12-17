package uk.gov.laa.ccms.caab.assessment.service;

import jakarta.persistence.criteria.Predicate;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Example;
import org.springframework.data.jpa.convert.QueryByExamplePredicateBuilder;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import uk.gov.laa.ccms.caab.assessment.constants.OpaAssessmentLogMap;
import uk.gov.laa.ccms.caab.assessment.entity.OpaAssessmentLog;
import uk.gov.laa.ccms.caab.assessment.entity.OpaAttribute;
import uk.gov.laa.ccms.caab.assessment.entity.OpaCheckpoint;
import uk.gov.laa.ccms.caab.assessment.entity.OpaEntity;
import uk.gov.laa.ccms.caab.assessment.entity.OpaListEntity;
import uk.gov.laa.ccms.caab.assessment.entity.OpaRelationship;
import uk.gov.laa.ccms.caab.assessment.entity.OpaRelationshipTarget;
import uk.gov.laa.ccms.caab.assessment.entity.OpaSession;
import uk.gov.laa.ccms.caab.assessment.exception.ApplicationException;
import uk.gov.laa.ccms.caab.assessment.mapper.AssessmentMapper;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentAttributeDetail;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentDetail;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentDetails;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentEntityDetail;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentEntityTypeDetail;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentRelationshipDetail;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentRelationshipTargetDetail;
import uk.gov.laa.ccms.caab.assessment.model.PatchAssessmentDetail;
import uk.gov.laa.ccms.caab.assessment.repository.OpaAssessmentLogRepository;
import uk.gov.laa.ccms.caab.assessment.repository.OpaSessionRepository;
import uk.gov.laa.ccms.caab.assessment.security.ProviderContext;

/** Service class for handling assessment requests. */
@Service
@RequiredArgsConstructor
public class AssessmentService {

  private final OpaSessionRepository opaSessionRepository;
  private final OpaAssessmentLogRepository opaAssessmentLogRepository;

  private final AssessmentMapper assessmentMapper;

  /**
   * Get assessments based on the criteria.
   *
   * @param criteria the criteria to filter the assessments
   * @return the list of assessments
   */
  public AssessmentDetails getAssessments(
      final AssessmentDetail criteria, final List<String> names) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    AssessmentDetail scopedCriteria = scopeCriteriaToCallerProvider(criteria, callerProviderId);
    OpaSession example = assessmentMapper.toOpaSession(scopedCriteria);
    if (example != null) {
      example.setOwnerId(callerProviderId);
    }

    List<OpaSession> opaSessions =
        opaSessionRepository.findAll(
            buildQuerySpecification(Example.of(example), names, callerProviderId));

    return assessmentMapper.toAssessmentDetails(opaSessions);
  }

  /**
   * Get assessment based on the assessment id.
   *
   * @param assessmentId the assessment id
   * @return the assessment
   * @throws ApplicationException if the assessment is not found or owned by another provider
   */
  public AssessmentDetail getAssessment(Long assessmentId) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    OpaSession session =
        opaSessionRepository
            .findById(assessmentId)
            .orElseThrow(
                () ->
                    new ApplicationException(
                        String.format("Assessment with id %s not found", assessmentId),
                        HttpStatus.NOT_FOUND));
    verifySessionOwnership(session, callerProviderId);
    return assessmentMapper.toAssessmentDetail(session);
  }

  /**
   * Creates an assessment and saves it to the repository.
   *
   * @param assessmentDetail the details of the assessment to be created
   * @return the ID of the created assessment
   */
  @Transactional
  public Long createAssessment(final AssessmentDetail assessmentDetail) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    if (assessmentDetail == null
        || assessmentDetail.getProviderId() == null
        || !providerIdsEqual(callerProviderId, assessmentDetail.getProviderId())) {
      throw new ApplicationException("Access denied for provider", HttpStatus.FORBIDDEN);
    }
    verifyNestedRowOwnership(new OpaSession(), assessmentDetail);
    assessmentDetail.setId(null);
    assessmentDetail.setProviderId(callerProviderId);

    OpaSession assessment = assessmentMapper.toOpaSession(assessmentDetail);
    assessment.setOwnerId(callerProviderId);
    opaSessionRepository.save(assessment);

    return assessment.getId();
  }

  /**
   * Deletes OpaSession entities and their associated logs from the repository based on the
   * specified assessment criteria and a list of assessment types.
   *
   * @param criteria the assessment details used as the deletion criteria.
   * @param names a list of assessment types used to further filter which assessments to delete.
   */
  @Transactional
  public void deleteAssessments(final AssessmentDetail criteria, final List<String> names) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    AssessmentDetail scopedCriteria = scopeCriteriaToCallerProvider(criteria, callerProviderId);

    OpaSession example = assessmentMapper.toOpaSession(scopedCriteria);
    if (example != null) {
      example.setOwnerId(callerProviderId);
    }

    List<OpaSession> sessionsToDelete =
        opaSessionRepository.findAll(
            buildQuerySpecification(Example.of(example), names, callerProviderId));

    Set<OpaAssessmentLog> logsToDelete = collectLogsToDelete(sessionsToDelete);

    deleteLogs(logsToDelete);
    if (!sessionsToDelete.isEmpty()) {
      opaSessionRepository.deleteAll(sessionsToDelete);
    }
  }

  /**
   * Collects assessment logs that are associated with the sessions to be deleted.
   *
   * @param sessionsToDelete the list of sessions to delete
   * @return a set of assessment logs to delete
   */
  protected Set<OpaAssessmentLog> collectLogsToDelete(List<OpaSession> sessionsToDelete) {
    Set<OpaAssessmentLog> logsToDelete = new HashSet<>();

    for (OpaSession session : sessionsToDelete) {
      String sessionAssessmentType = session.getAssessment();

      String logAssessmentType =
          OpaAssessmentLogMap.findLogAssessmentTypeBySessionAssessmentType(sessionAssessmentType);

      if (logAssessmentType != null) {
        List<OpaAssessmentLog> assessmentLogs =
            opaAssessmentLogRepository.findByTargetIdAndAssessment(
                session.getTargetId(), logAssessmentType);
        for (OpaAssessmentLog assessmentLog : assessmentLogs) {
          if (providerIdsEqual(session.getOwnerId(), assessmentLog.getOwnerId())) {
            logsToDelete.add(assessmentLog);
          }
        }
      }
    }

    return logsToDelete;
  }

  /**
   * Deletes the provided assessment logs from the repository.
   *
   * @param logsToDelete the set of assessment logs to delete
   */
  protected void deleteLogs(Set<OpaAssessmentLog> logsToDelete) {
    if (!logsToDelete.isEmpty()) {
      opaAssessmentLogRepository.deleteAll(logsToDelete);
    }
  }

  /**
   * Deletes a checkpoint from an assessment. When an expected checksum is given, the checkpoint row
   * is locked and deleted only if its interview data still has that checksum, so a caller cannot
   * delete a checkpoint that was rewritten after it read it.
   *
   * @param assessmentId the ID of the assessment to delete the checkpoint from
   * @param expectedChecksum SHA-256 hex of the interview data the caller read (optionally quoted as
   *     an entity tag), or null to delete unconditionally
   * @throws ApplicationException NOT_FOUND if the assessment or its checkpoint does not exist, or
   *     PRECONDITION_FAILED if the checkpoint no longer matches the expected checksum, or FORBIDDEN
   *     if the assessment is owned by another provider
   */
  @Transactional
  public void deleteCheckpoint(final Long assessmentId, final String expectedChecksum) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    final String ownerId =
        opaSessionRepository
            .findOwnerIdById(assessmentId)
            .orElseThrow(
                () ->
                    new ApplicationException(
                        String.format("Assessment checkpoint with id: %s not found", assessmentId),
                        HttpStatus.NOT_FOUND));
    verifyAssessmentOwnership(ownerId, callerProviderId);

    if (expectedChecksum != null) {
      final boolean unchanged =
          opaSessionRepository
              .findCheckpointForUpdate(assessmentId)
              .map(OpaCheckpoint::getInterviewData)
              .map(CheckpointChecksum::of)
              .filter(checksum -> checksum.equalsIgnoreCase(stripEntityTag(expectedChecksum)))
              .isPresent();
      if (!unchanged) {
        throw new ApplicationException(
            String.format("Assessment checkpoint with id: %s has changed", assessmentId),
            HttpStatus.PRECONDITION_FAILED);
      }
    }

    final OpaSession assessment =
        opaSessionRepository
            .findById(assessmentId)
            .filter(session -> session.getCheckpoint() != null)
            .orElseThrow(
                () ->
                    new ApplicationException(
                        String.format("Assessment checkpoint with id: %s not found", assessmentId),
                        HttpStatus.NOT_FOUND));
    assessment.getCheckpoint().setOpaSession(null);
    assessment.setCheckpoint(null);
    opaSessionRepository.save(assessment);
  }

  private static String stripEntityTag(final String entityTag) {
    String value = entityTag.trim();
    if (value.startsWith("W/")) {
      value = value.substring(2);
    }
    if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
      value = value.substring(1, value.length() - 1);
    }
    return value;
  }

  /**
   * Updates an assessment in the database.
   *
   * @param assessmentId The ID of the assessment to update.
   * @param assessment The new details to be applied to the assessment.
   * @throws ApplicationException if the assessment does not exist or is owned by another provider.
   */
  @Transactional
  public void updateAssessment(final Long assessmentId, final AssessmentDetail assessment) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    OpaSession existingSession =
        opaSessionRepository
            .findById(assessmentId)
            .orElseThrow(
                () ->
                    new ApplicationException(
                        String.format("Assessment with id %s not found", assessmentId),
                        HttpStatus.NOT_FOUND));
    verifySessionOwnership(existingSession, callerProviderId);
    if (assessment == null) {
      throw new ApplicationException("Assessment request body is required", HttpStatus.BAD_REQUEST);
    }
    if (assessment.getProviderId() != null
        && !providerIdsEqual(callerProviderId, assessment.getProviderId())) {
      throw new ApplicationException("Access denied for provider", HttpStatus.FORBIDDEN);
    }
    if (assessment.getId() != null && !assessment.getId().equals(assessmentId)) {
      throw new ApplicationException(
          "Assessment id in body does not match path parameter", HttpStatus.BAD_REQUEST);
    }
    verifyNestedRowOwnership(existingSession, assessment);
    assessment.setId(assessmentId);
    assessment.setProviderId(callerProviderId);
    OpaSession session = assessmentMapper.toOpaSession(assessment);
    session.setId(assessmentId);
    session.setOwnerId(callerProviderId);
    opaSessionRepository.save(session);
  }

  /**
   * Patches an assessment's details in the database.
   *
   * @param assessmentId The ID of the assessment to update.
   * @param patch The new details to be applied to the assessment.
   * @throws ApplicationException if the assessment does not exist or is owned by another provider.
   */
  @Transactional
  public void patchAssessment(final Long assessmentId, final PatchAssessmentDetail patch) {
    String callerProviderId = ProviderContext.getRequiredProviderId();
    OpaSession opaSession =
        opaSessionRepository
            .findById(assessmentId)
            .orElseThrow(
                () ->
                    new ApplicationException(
                        String.format("Assessment with id %s not found", assessmentId),
                        HttpStatus.NOT_FOUND));
    verifySessionOwnership(opaSession, callerProviderId);
    if (patch != null
        && patch.getProviderId() != null
        && !providerIdsEqual(callerProviderId, patch.getProviderId())) {
      throw new ApplicationException("Access denied for provider", HttpStatus.FORBIDDEN);
    }
    if (patch != null) {
      if (patch.getProviderId() != null) {
        patch.setProviderId(callerProviderId);
      }
      assessmentMapper.mapIntoOpaSession(opaSession, patch);
    }
    opaSession.setOwnerId(callerProviderId);
    opaSessionRepository.save(opaSession);
  }

  private static AssessmentDetail scopeCriteriaToCallerProvider(
      final AssessmentDetail criteria, final String callerProviderId) {
    AssessmentDetail effectiveCriteria = criteria != null ? criteria : new AssessmentDetail();
    if (effectiveCriteria.getProviderId() != null
        && !providerIdsEqual(callerProviderId, effectiveCriteria.getProviderId())) {
      throw new ApplicationException("Access denied for provider", HttpStatus.FORBIDDEN);
    }
    effectiveCriteria.setProviderId(callerProviderId);
    return effectiveCriteria;
  }

  private static void verifySessionOwnership(
      final OpaSession session, final String callerProviderId) {
    verifyAssessmentOwnership(session.getOwnerId(), callerProviderId);
  }

  private static void verifyAssessmentOwnership(
      final String ownerId, final String callerProviderId) {
    if (!providerIdsEqual(callerProviderId, ownerId)) {
      throw new ApplicationException("Access denied for assessment", HttpStatus.FORBIDDEN);
    }
  }

  private static boolean providerIdsEqual(final String left, final String right) {
    return ProviderContext.normalizeProviderId(left)
        .flatMap(
            normalizedLeft ->
                ProviderContext.normalizeProviderId(right).map(normalizedLeft::equals))
        .orElse(false);
  }

  private static void verifyNestedRowOwnership(
      final OpaSession existingSession, final AssessmentDetail assessment) {
    Set<Long> listEntityIds = new HashSet<>();
    Set<Long> entityIds = new HashSet<>();
    Set<Long> attributeIds = new HashSet<>();
    Set<Long> relationshipIds = new HashSet<>();
    Set<Long> relationshipTargetIds = new HashSet<>();

    for (OpaListEntity listEntity :
        existingSession.getOpaListEntities() != null
            ? existingSession.getOpaListEntities()
            : List.<OpaListEntity>of()) {
      addId(listEntityIds, listEntity.getId());
      for (OpaEntity entity :
          listEntity.getOpaEntities() != null
              ? listEntity.getOpaEntities()
              : List.<OpaEntity>of()) {
        addId(entityIds, entity.getId());
        for (OpaAttribute attribute :
            entity.getOpaAttributes() != null
                ? entity.getOpaAttributes()
                : List.<OpaAttribute>of()) {
          addId(attributeIds, attribute.getId());
        }
        for (OpaRelationship relationship :
            entity.getRelations() != null ? entity.getRelations() : List.<OpaRelationship>of()) {
          addId(relationshipIds, relationship.getId());
          for (OpaRelationshipTarget target :
              relationship.getRelationshipTargets() != null
                  ? relationship.getRelationshipTargets()
                  : Set.<OpaRelationshipTarget>of()) {
            addId(relationshipTargetIds, target.getId());
          }
        }
      }
    }

    for (AssessmentEntityTypeDetail listEntity :
        assessment.getEntityTypes() != null
            ? assessment.getEntityTypes()
            : List.<AssessmentEntityTypeDetail>of()) {
      verifyNestedId(listEntity.getId(), listEntityIds);
      for (AssessmentEntityDetail entity :
          listEntity.getEntities() != null
              ? listEntity.getEntities()
              : List.<AssessmentEntityDetail>of()) {
        verifyNestedId(entity.getId(), entityIds);
        for (AssessmentAttributeDetail attribute :
            entity.getAttributes() != null
                ? entity.getAttributes()
                : List.<AssessmentAttributeDetail>of()) {
          verifyNestedId(attribute.getId(), attributeIds);
        }
        for (AssessmentRelationshipDetail relationship :
            entity.getRelations() != null
                ? entity.getRelations()
                : List.<AssessmentRelationshipDetail>of()) {
          verifyNestedId(relationship.getId(), relationshipIds);
          for (AssessmentRelationshipTargetDetail target :
              relationship.getRelationshipTargets() != null
                  ? relationship.getRelationshipTargets()
                  : List.<AssessmentRelationshipTargetDetail>of()) {
            verifyNestedId(target.getId(), relationshipTargetIds);
          }
        }
      }
    }
  }

  private static void addId(final Set<Long> ids, final Long id) {
    if (id != null) {
      ids.add(id);
    }
  }

  private static void verifyNestedId(final Long id, final Set<Long> ownedIds) {
    if (id != null && !ownedIds.contains(id)) {
      throw new ApplicationException("Access denied for assessment child", HttpStatus.FORBIDDEN);
    }
  }

  /**
   * Constructs a query specification based on a provided example and a list of names.
   *
   * @param assessment the example of OpaSession to filter query results.
   * @param names a list of names to include in the query; may be null or empty.
   * @return the Specification object that constructs the predicate for querying.
   */
  protected Specification<OpaSession> buildQuerySpecification(
      final Example<OpaSession> assessment, final List<String> names, final String ownerId) {
    return (root, query, builder) -> {
      List<Predicate> predicates = new ArrayList<>();

      if (names != null && !names.isEmpty()) {
        predicates.add(root.get("assessment").in(names));
      }

      List<String> ownerIdVariants = ProviderContext.providerIdVariants(ownerId);
      if (!ownerIdVariants.isEmpty()) {
        predicates.add(root.get("ownerId").in(ownerIdVariants));
      } else {
        predicates.add(builder.disjunction());
      }

      OpaSession probe = assessment.getProbe();
      OpaSession ownerlessProbe = new OpaSession();
      ownerlessProbe.setId(probe.getId());
      ownerlessProbe.setTargetId(probe.getTargetId());
      ownerlessProbe.setAssessment(probe.getAssessment());
      ownerlessProbe.setStatus(probe.getStatus());
      ownerlessProbe.setOpaListEntities(probe.getOpaListEntities());
      ownerlessProbe.setCheckpoint(probe.getCheckpoint());
      ownerlessProbe.setAuditTrail(probe.getAuditTrail());

      Predicate examplePredicate =
          QueryByExamplePredicateBuilder.getPredicate(
              root, builder, Example.of(ownerlessProbe, assessment.getMatcher()));

      if (examplePredicate != null) {
        predicates.add(examplePredicate);
      }

      return builder.and(predicates.toArray(new Predicate[0]));
    };
  }
}
