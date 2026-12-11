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
import org.apache.commons.csv.*
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{ Sink, Source }
import play.api.Logging
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.preferencesadminfrontend.config.BulkOptOutsConfig

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import scala.jdk.CollectionConverters.*
import uk.gov.hmrc.preferencesadminfrontend.model.{ BulkEmailOptOutResult, FailedCallBulkEmailOptOutResult, FraudEmailRecord, ProcessedBulkEmailOptOutResult }

import scala.concurrent.duration.DurationInt
import java.nio.file.Path
import scala.concurrent.{ ExecutionContext, Future }

class BulkFraudEmailOptOutsService @Inject() (
  entityResolverConnector: EntityResolverConnector,
  bulkOptOutsConfig: BulkOptOutsConfig
) extends Logging {

  private val expectedHeaders = Seq("nino", "utr", "email")
  private val commaWithSpace = ", "
  private val emptyString = ""

  def readBulkEmailOptOutsFromFile(path: Path): Either[String, Seq[FraudEmailRecord]] =
    path match {
      case path if Option(path).isEmpty || !Files.exists(path) || !Files.isRegularFile(path) =>
        Left("CSV file is missing")
      case path if Files.size(path) == 0 => Left("CSV file is empty")
      case _                             => readAndValidateCsv(path)
    }

  private def readAndValidateCsv(path: Path): Either[String, Seq[FraudEmailRecord]] =
    try {
      val reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)

      try {

        val parser = CSVFormat.DEFAULT
          .builder()
          .setHeader()
          .setSkipHeaderRecord(true)
          .setTrim(true)
          .get()
          .parse(reader)

        try {

          val actualHeaders =
            parser.getHeaderNames.asScala
              .map(_.replace("\uFEFF", emptyString).trim.toLowerCase)
              .toSeq

          validateHeaders(actualHeaders).flatMap { _ =>
            val records = parser.getRecords.asScala.toSeq

            if (records.isEmpty) {
              Left("CSV contains headers but no data")
            } else {
              validateRecords(records, actualHeaders)
            }
          }

        } finally
          parser.close()

      } finally
        reader.close()

    } catch {
      case ex: Exception =>
        Left(s"Unable to read CSV: ${ex.getMessage}")
    }

  private def validateHeaders(actualHeaders: Seq[String]): Either[String, Unit] =
    actualHeaders match {
      case headers if headers.isEmpty                                   => Left("CSV headers are missing")
      case headers if actualHeaders.distinct.size != actualHeaders.size => Left("CSV contains duplicate headers")
      case headers =>
        val missingHeaders = expectedHeaders.diff(actualHeaders)

        if (missingHeaders.nonEmpty) {
          Left(
            s"Required headers missing: ${missingHeaders.mkString(commaWithSpace)}"
          )
        } else {
          Right(())
        }
    }

  private def validateRecords(records: Seq[CSVRecord], headers: Seq[String]): Either[String, Seq[FraudEmailRecord]] = {

    val ninoIndex = headers.indexOf("nino")
    val utrIndex = headers.indexOf("utr")
    val emailIndex = headers.indexOf("email")

    val validatedUsers = records.zipWithIndex.map { case (record, index) =>
      val rowNumber = index + 2

      if (record.size() != headers.size) {
        Left(
          s"Invalid number of columns at row $rowNumber"
        )
      } else {

        val nino = record.get(ninoIndex).trim
        val sautr = record.get(utrIndex).trim
        val email = record.get(emailIndex).trim

        if (nino.nonEmpty && sautr.nonEmpty && email.nonEmpty) {
          Right(
            FraudEmailRecord(
              nino = nino,
              sautr = sautr,
              email = email
            )
          )
        } else {
          Left(
            s"nino or utr or email is missing at row $rowNumber"
          )
        }
      }
    }

    validatedUsers.collectFirst { case Left(error) =>
      error
    } match {
      case Some(error) => Left(error)
      case None        => Right(validatedUsers.collect { case Right(fraudEmailPayload) => fraudEmailPayload })
    }
  }

  def processFraudEmailRecords(
    emailRecords: Seq[FraudEmailRecord]
  )(implicit ec: ExecutionContext, mat: Materializer, hc: HeaderCarrier): Future[List[BulkEmailOptOutResult]] =
    Source(emailRecords)
      .throttle(bulkOptOutsConfig.maxOptOutsPerSecond, 1.second)
      .mapAsync(parallelism = 2) { emailRecord =>
        entityResolverConnector
          .fraudEmailOptOut(emailRecord)
          .map { optOutResult =>
            ProcessedBulkEmailOptOutResult(emailRecord.email, optOutResult)
          }
          .recover { case throwable: Throwable =>
            logger.error(s"Bulk opt out processing failed for ${emailRecord.email} record", throwable)
            FailedCallBulkEmailOptOutResult(emailRecord.email)
          }
      }
      .runWith(Sink.seq)
      .map(results => results.toList)

}
