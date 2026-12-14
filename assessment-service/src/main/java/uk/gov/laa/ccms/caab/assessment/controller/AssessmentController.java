package uk.gov.laa.ccms.caab.assessment.controller;

import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import uk.gov.laa.ccms.caab.assessment.api.AssessmentsApi;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentDetail;
import uk.gov.laa.ccms.caab.assessment.model.AssessmentDetails;
import uk.gov.laa.ccms.caab.assessment.model.PatchAssessmentDetail;
import uk.gov.laa.ccms.caab.assessment.service.AssessmentService;

/** Controller handling assessment requests. */
@RestController
@RequiredArgsConstructor
public class AssessmentController implements AssessmentsApi {

  private final AssessmentService assessmentService;

  /**
   * Retrieves a single assessment by its ID.
   *
   * @param assessmentId The ID of the assessment to retrieve.
   * @return ResponseEntity containing the requested AssessmentDetail.
   */
  @Override
  public ResponseEntity<AssessmentDetail> getAssessment(
      final String caabProviderId, final Long assessmentId) {

    return ResponseEntity.ok(assessmentService.getAssessment(assessmentId));
  }

  /**
   * Retrieves a list of assessments matching the given criteria.
   *
   * @param name The name to search for.
   * @param providerId The provider ID to search for.
   * @param caseReferenceNumber The case reference number to search for.
   * @param status The status to search for.
   * @return ResponseEntity containing the list of matching AssessmentDetails.
   */
  @Override
  public ResponseEntity<AssessmentDetails> getAssessments(
      final String caabProviderId,
      final List<String> name,
      final String providerId,
      final String caseReferenceNumber,
      final String status) {

    AssessmentDetail criteria =
        new AssessmentDetail()
            .providerId(providerId)
            .caseReferenceNumber(caseReferenceNumber)
            .status(status);

    return ResponseEntity.ok(assessmentService.getAssessments(criteria, name));
  }

  @Override
  public ResponseEntity<Void> createAssessment(
      final String caabProviderId,
      final String caabUserLoginId,
      final AssessmentDetail assessment) {

    Long assessmentId = assessmentService.createAssessment(assessment);

    URI uri =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(assessmentId)
            .toUri();

    return ResponseEntity.created(uri).build();
  }

  @Override
  public ResponseEntity<Void> deleteAssessmentCheckpoint(
      final String caabProviderId,
      final Long assessmentId,
      final String caabUserLoginId,
      final String ifMatch) {

    assessmentService.deleteCheckpoint(assessmentId, ifMatch);

    return ResponseEntity.noContent().build();
  }

  /**
   * Deletes assessments based on given criteria and a list of names.
   *
   * @param caabUserLoginId the login ID of the CAAB user initiating the request.
   * @param providerId the identifier of the provider.
   * @param caseReferenceNumber the reference number of the case.
   * @param name the list of names associated with the assessments.
   * @param status the status of the assessments to be deleted.
   * @return ResponseEntity representing an HTTP 204 No Content status.
   */
  @Override
  public ResponseEntity<Void> deleteAssessments(
      final String caabProviderId,
      final String caabUserLoginId,
      final String caseReferenceNumber,
      final List<String> name,
      final String providerId,
      final String status) {

    AssessmentDetail criteria =
        new AssessmentDetail()
            .providerId(providerId)
            .caseReferenceNumber(caseReferenceNumber)
            .status(status);

    assessmentService.deleteAssessments(criteria, name);

    return new ResponseEntity<>(HttpStatus.NO_CONTENT);
  }

  /**
   * Patches an assessment with the provided details.
   *
   * @param assessmentId The ID of the assessment to update.
   * @param caabUserLoginId The CAAB user login ID performing the update.
   * @param patch The patch to update the assessment with.
   * @return ResponseEntity with the status of the update operation.
   */
  @Override
  public ResponseEntity<Void> patchAssessment(
      final String caabProviderId,
      final Long assessmentId,
      final String caabUserLoginId,
      final PatchAssessmentDetail patch) {

    assessmentService.patchAssessment(assessmentId, patch);
    return new ResponseEntity<>(HttpStatus.NO_CONTENT);
  }

  /**
   * updates an assessment.
   *
   * @param assessmentId The ID of the assessment to update.
   * @param caabUserLoginId The CAAB user login ID performing the update.
   * @param assessment The details to update the assessment with.
   * @return ResponseEntity with the status of the update operation.
   */
  @Override
  public ResponseEntity<Void> updateAssessment(
      final String caabProviderId,
      final Long assessmentId,
      final String caabUserLoginId,
      final AssessmentDetail assessment) {

    assessmentService.updateAssessment(assessmentId, assessment);
    return new ResponseEntity<>(HttpStatus.NO_CONTENT);
  }
}
