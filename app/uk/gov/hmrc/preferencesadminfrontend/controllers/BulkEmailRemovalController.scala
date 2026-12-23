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
import org.mongodb.scala.bson.ObjectId
import play.api.Logging
import play.api.i18n.I18nSupport
import play.api.libs.Files.TemporaryFile

import java.nio.file.Files
import play.api.mvc.*
import uk.gov.hmrc.play.bootstrap.frontend.controller.FrontendController
import uk.gov.hmrc.preferencesadminfrontend.auth.StrideAuth
import uk.gov.hmrc.preferencesadminfrontend.config.AppConfig
import uk.gov.hmrc.preferencesadminfrontend.connectors.EntityResolverConnector
import uk.gov.hmrc.preferencesadminfrontend.model.EmailRemovalStatus.NotStarted
import uk.gov.hmrc.preferencesadminfrontend.{ emptyString, instantNow, semiColonWithSpace }
import uk.gov.hmrc.preferencesadminfrontend.model.{ BulkEmailRemoval, FraudEmailRecord, OptedOut, ParsedFraudEmailRecordsResult, ProcessedBulkEmailOptOutResult }
import uk.gov.hmrc.preferencesadminfrontend.services.BulkFraudEmailOptOutsService
import uk.gov.hmrc.preferencesadminfrontend.views.html.bulkEmailRemoval.{ bulk_email_removal_confirmation, bulk_email_removal_home }
import uk.gov.hmrc.preferencesadminfrontend.views.messages.BulkUploadErrorMessages

import javax.inject.{ Inject, Singleton }
import scala.concurrent.{ ExecutionContext, Future }
import scala.util.control.NonFatal

@Singleton
class BulkEmailRemovalController @Inject() (
  bulkEmailRemovalHomeView: bulk_email_removal_home,
  bulkEmailRemovalConfirmationView: bulk_email_removal_confirmation,
  strideAuth: StrideAuth,
  bulkFraudEmailOptOutsService: BulkFraudEmailOptOutsService,
  entityResolverConnector: EntityResolverConnector,
  val mcc: MessagesControllerComponents
)(implicit
  appConfig: AppConfig,
  ec: ExecutionContext,
  actorSystem: ActorSystem
) extends FrontendController(mcc) with I18nSupport with Logging {

  val showPage: Action[AnyContent] = strideAuth.authorisedFromStride { implicit request => user =>
    Future.successful(Ok(bulkEmailRemovalHomeView()))
  }

  def uploadBulkEmailsAndProcess(): Action[MultipartFormData[TemporaryFile]] = Action.async(parse.multipartFormData) {
    implicit request =>
      request.body
        .file("csvFile")
        .map { filePart =>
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
                val fileName: Option[String] = Option(path.getFileName).map(_.toString)

                saveThenProcess(fileName, parsedEmailRecords)
              }
            }
          }
        }
        .getOrElse(Future.successful(Ok(bulkEmailRemovalHomeView(Some(BulkUploadErrorMessages.noCsvFileSelected)))))
  }

  private def saveThenProcess(fileName: Option[String], parsedEmailRecords: ParsedFraudEmailRecordsResult)(implicit
    request: Request[_]
  ): Future[Result] =
    for {
      _ <- Future.traverse(parsedEmailRecords.emailRecords) { emailRecord =>
             saveFraudEmailRecords(fileName, emailRecord).recover { case NonFatal(ex) =>
               logger.error(s"Save failed for email record with ${emailRecord.email}")
             }
           }
      result <- processFraudEmailRecords(parsedEmailRecords)
    } yield result

  private def saveFraudEmailRecords(fileName: Option[String], emailRecord: FraudEmailRecord)(implicit
    request: Request[_]
  ) =
    entityResolverConnector.saveFraudEmailRecord(populateBulkEmailRemoval(fileName, emailRecord)).flatMap { res =>
      if (res.status == OK) {
        Future.successful(())
      } else {
        Future.failed(RuntimeException(s"error occurred while saving the email record for ${emailRecord.email}"))
      }
    }

  private def populateBulkEmailRemoval(fileName: Option[String], emailRecord: FraudEmailRecord) =
    BulkEmailRemoval(
      _id = new ObjectId(),
      nino = emailRecord.nino,
      sautr = emailRecord.sautr,
      emailId = emailRecord.email,
      status = NotStarted,
      uploadedUerId = emailRecord.email,
      dateUploaded = instantNow(),
      fileName = fileName
    )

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
