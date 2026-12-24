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

package uk.gov.hmrc.preferencesadminfrontend.services

import uk.gov.hmrc.preferencesadminfrontend.connectors.EntityResolverConnector

import javax.inject.Inject
import org.apache.pekko.stream.scaladsl.Source

import java.nio.file.Path
import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.stream.connectors.csv.scaladsl.CsvParsing
import org.apache.pekko.stream.scaladsl.{ FileIO, Flow, Sink }
import org.apache.pekko.util.ByteString
import play.api.Logging
import uk.gov.hmrc.preferencesadminfrontend.config.BulkOptOutsConfig
import uk.gov.hmrc.preferencesadminfrontend.model.{ AlreadyOptedOut, BulkEmailOptOutResult, BulkEmailRemoval, FailedCallBulkEmailOptOutResult, FraudEmailPayloadStatus, FraudEmailRecord, OptedOut, ParsedFraudEmailRecordsResult, PreferenceNotFound, ProcessedBulkEmailOptOutResult }
import org.apache.pekko.stream.Materializer
import org.mongodb.scala.bson.ObjectId
import play.api.http.Status.{ NOT_FOUND, OK }
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.preferencesadminfrontend.*
import uk.gov.hmrc.preferencesadminfrontend.model.EmailRemovalStatus.{ Failed, NotStarted, Success }

import scala.util.control.NonFatal
import scala.concurrent.duration.DurationInt
import scala.concurrent.{ ExecutionContext, Future }

class BulkFraudEmailOptOutsService @Inject() (
  entityResolverConnector: EntityResolverConnector,
  bulkOptOutsConfig: BulkOptOutsConfig
) extends Logging {
  private val requiredHeaders = Seq("nino", "utr", "email")
  private val emailRegex = """^([a-zA-Z0-9.!#$%&’'*+/=?^_`{|}~-]+)@([a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)*)$""".r

  def readBulkEmailOptOutsFromFile(path: Path)(implicit system: ActorSystem): Future[ParsedFraudEmailRecordsResult] = {
    import system.dispatcher
    FileIO
      .fromPath(path)
      .via(CsvParsing.lineScanner())
      .via(parseRows)
      .runWith(Sink.fold(ParsedFraudEmailRecordsResult(Nil, Nil)) {
        case (acc, Right(emailRec)) => acc.copy(emailRecords = emailRec :: acc.emailRecords)
        case (acc, Left(e))         => acc.copy(errors = e :: acc.errors)
      })
      .map(r => ParsedFraudEmailRecordsResult(r.emailRecords.reverse, r.errors.reverse))
  }

  private val parseRows: Flow[List[ByteString], Either[String, FraudEmailRecord], _] =
    Flow[List[ByteString]].flatMapPrefix(1) {
      case Seq(headerRow) =>
        val headers = headerRow.map(_.utf8String.replace("\uFEFF", emptyString).trim.toLowerCase)

        val duplicates = headers.groupBy(identity).collect { case (h, occ) if occ.size > 1 => h }
        val missing = requiredHeaders.filterNot(headers.contains)

        if (duplicates.nonEmpty) {
          headerError(s"header: duplicate columns: ${duplicates.mkString(commaWithSpace)}")
        } else if (missing.nonEmpty) {
          headerError(
            s"header: missing columns: ${missing.mkString(commaWithSpace)} (found: ${headers.mkString(commaWithSpace)})"
          )
        } else {
          val index: Map[String, Int] = headers.zipWithIndex.toMap
          Flow[List[ByteString]]
            .filterNot(row => row.forall(_.isEmpty))
            .zipWithIndex
            .map { case (row, i) => populateFraudEmailRecords(i + 2, row, index) }
        }

      case _ =>
        headerError("header: file is empty, no header row")
    }

  // Emits an error, cancels upstream (so the file stops being read) and completes
  private def headerError(msg: String): Flow[List[ByteString], Either[String, FraudEmailRecord], _] =
    Flow.fromSinkAndSource(
      Sink.cancelled[List[ByteString]],
      Source.single[Either[String, FraudEmailRecord]](Left(msg))
    )

  private def populateFraudEmailRecords(
    line: Long,
    row: List[ByteString],
    index: Map[String, Int]
  ): Either[String, FraudEmailRecord] = {
    val cells = row.map(_.utf8String.trim)

    def field(col: String): Either[String, String] =
      cells.lift(index(col)) match {
        case None =>
          Left(s"$col: column is missing (row has ${cells.size} columns)")
        case Some(v) if v.isEmpty =>
          Left(s"$col: value is empty")
        case Some(v) if col == "email" && !emailRegex.matches(v) =>
          Left(s"email: invalid email '$v'")
        case Some(v) =>
          Right(v)
      }

    (field("nino"), field("utr"), field("email")) match {
      case (Right(nino), Right(utr), Right(email)) =>
        Right(FraudEmailRecord(nino, utr, email))

      case (nino, utr, email) =>
        val errors = List(nino, utr, email).collect { case Left(msg) => msg }
        Left(s"${errors.mkString(semiColonWithSpace)} (line $line)")
    }
  }

  def processFraudEmailRecords(
    emailRecords: Seq[FraudEmailRecord]
  )(implicit ec: ExecutionContext, mat: Materializer, hc: HeaderCarrier): Future[List[BulkEmailOptOutResult]] =
    Source(emailRecords)
      .throttle(bulkOptOutsConfig.maxOptOutsPerSecond, 1.second)
      .mapAsync(parallelism = 2) { emailRecord =>
        for {
          res <- entityResolverConnector
                   .saveFraudEmailRecord(populateBulkEmailRemoval(emailRecord))
                   .flatMap { res1 =>
                     if (res1.status == OK) {
                       Future.successful(())
                     } else {
                       Future.failed(
                         RuntimeException(s"error occurred while saving the email record for ${emailRecord.email}")
                       )
                     }
                   }
                   .recover { case NonFatal(ex) => () }

          optOutResult: BulkEmailOptOutResult <- entityResolverConnector
                                                   .fraudEmailOptOut(emailRecord)
                                                   .map { optOutRes =>
                                                     ProcessedBulkEmailOptOutResult(emailRecord.email, optOutRes)
                                                   }
                                                   .recover { case throwable: Throwable =>
                                                     logger.error(
                                                       s"Bulk opt out processing failed for ${emailRecord.email} record",
                                                       throwable
                                                     )
                                                     FailedCallBulkEmailOptOutResult(emailRecord.email)
                                                   }
          (statusForUpdate, reasonForUpdate: String) = statusAndReasonForUpdate(optOutResult)
          emailPayloadStatus = FraudEmailPayloadStatus(statusForUpdate, emailRecord)
          updateResponse <- entityResolverConnector.updateFraudEmailRecord(emailPayloadStatus)
        } yield {
          updateResponse.status match {
            case OK        => logger.info("Email record has been successfully updated")
            case NOT_FOUND => logger.warn("Email record could not be found hence not updated")
            case _         => logger.error("Error occurred and Email record could not be updated")
          }
          optOutResult
        }

      }
      .runWith(Sink.seq)
      .map(results => results.toList)

  private def statusAndReasonForUpdate(optOutResult: BulkEmailOptOutResult): (Success.type | Failed.type, String) =
    optOutResult match {
      case ProcessedBulkEmailOptOutResult(_, OptedOut)           => (Success, "Successfully opted out")
      case ProcessedBulkEmailOptOutResult(_, AlreadyOptedOut)    => (Failed, "AlreadyOptedOut")
      case ProcessedBulkEmailOptOutResult(_, PreferenceNotFound) => (Failed, "PreferenceNotFound")
      case _                                                     => (Failed, "Error occurred during the process")
    }

  private def populateBulkEmailRemoval(emailRecord: FraudEmailRecord) =
    BulkEmailRemoval(
      _id = new ObjectId(),
      nino = emailRecord.nino,
      sautr = emailRecord.sautr,
      emailId = emailRecord.email,
      status = NotStarted,
      uploadedUerId = emailRecord.email,
      dateUploaded = instantNow()
    )

}
