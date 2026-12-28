/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.preferencesadminfrontend.controllers

import org.apache.pekko.actor.ActorSystem
import play.api.Logging
import play.api.i18n.I18nSupport
import play.api.libs.Files.TemporaryFile

import java.nio.file.Files
import play.api.mvc.*
import uk.gov.hmrc.play.bootstrap.frontend.controller.FrontendController
import uk.gov.hmrc.preferencesadminfrontend.auth.{ OperatorDetails, StrideAuth }
import uk.gov.hmrc.preferencesadminfrontend.config.AppConfig
import uk.gov.hmrc.preferencesadminfrontend.{ emptyString, semiColonWithSpace }
import uk.gov.hmrc.preferencesadminfrontend.model.{ OptedOut, ParsedFraudEmailRecordsResult, ProcessedBulkEmailOptOutResult }
import uk.gov.hmrc.preferencesadminfrontend.services.BulkFraudEmailOptOutsService
import uk.gov.hmrc.preferencesadminfrontend.views.html.bulkEmailRemoval.{ bulk_email_removal_confirmation, bulk_email_removal_home }
import uk.gov.hmrc.preferencesadminfrontend.views.messages.BulkUploadErrorMessages

import javax.inject.{ Inject, Singleton }
import scala.concurrent.{ ExecutionContext, Future }

@Singleton
class BulkEmailRemovalController @Inject() (
  bulkEmailRemovalHomeView: bulk_email_removal_home,
  bulkEmailRemovalConfirmationView: bulk_email_removal_confirmation,
  strideAuth: StrideAuth,
  bulkFraudEmailOptOutsService: BulkFraudEmailOptOutsService,
  val mcc: MessagesControllerComponents
)(implicit
  appConfig: AppConfig,
  ec: ExecutionContext,
  actorSystem: ActorSystem
) extends FrontendController(mcc) with I18nSupport with Logging {

  val showPage: Action[AnyContent] = strideAuth.authorisedFromStride { implicit request => user =>
    Future.successful(Ok(bulkEmailRemovalHomeView()))
  }

  def uploadBulkEmailsAndProcess(): Action[AnyContent] =
    strideAuth.authorisedFromStride { implicit request => user =>
      request.body.asMultipartFormData.flatMap(_.file("csvFile")) match {
        case Some(filePart) => processCsvFile(user, filePart)
        case None => Future.successful(Ok(bulkEmailRemovalHomeView(Some(BulkUploadErrorMessages.noCsvFileSelected))))
      }
    }

  private def processCsvFile(user: OperatorDetails, filePart: MultipartFormData.FilePart[TemporaryFile])(implicit
    request: Request[_]
  ) = {
    val userId = user.email

    val path = filePart.ref.path

    if (!Files.exists(path)) {
      Future.successful(Ok(bulkEmailRemovalHomeView(Some("CSV file is not found"))))
    } else {
      bulkFraudEmailOptOutsService.readBulkEmailOptOutsFromFile(path).flatMap { parsedEmailRecords =>
        val (headerErrors, rowErrors) = parsedEmailRecords.errors.partition(_.startsWith("header:"))

        if (headerErrors.nonEmpty) {
          Future.successful(
            Ok(
              bulkEmailRemovalHomeView(
                Some(headerErrors.map(_.replace("header:", emptyString)).mkString(semiColonWithSpace))
              )
            )
          )
        } else {
          // processFraudEmailRecords(parsedEmailRecords) /* has been commented in favour of first step of async processing
          val saveOperationResult: Seq[Future[Unit]] =
            bulkFraudEmailOptOutsService.saveFraudEmailRecord(userId, parsedEmailRecords.emailRecords)

          Future.sequence(saveOperationResult).map(_ => Ok(bulkEmailRemovalConfirmationView(List())))
        }
      }
    }
  }

  // Will be used once we have the complete solution
  private def processFraudEmailRecords(
    parsedEmailRecords: ParsedFraudEmailRecordsResult
  )(implicit request: Request[_]) =
    bulkFraudEmailOptOutsService.processFraudEmailRecords(parsedEmailRecords.emailRecords).map { bulkOptOut =>
      val optOutEmails: List[String] = bulkOptOut.collect {
        case ProcessedBulkEmailOptOutResult(email, OptedOut) => email
        case _                                               => emptyString
      }

      Ok(bulkEmailRemovalConfirmationView(optOutEmails.filter(_.nonEmpty)))
    }
}
