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

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import scala.jdk.CollectionConverters.*
import uk.gov.hmrc.preferencesadminfrontend.model.FraudEmailPayload

import java.nio.file.Path

class BulkFraudEmailOptOutsService @Inject()(entityResolverConnector: EntityResolverConnector){
    private val expectedHeaders = Seq("nino", "utr", "email")

    def readBulkEmailOptOutsFromFile(file: File): Either[String, Seq[FraudEmailPayload]] = {

      if (Option(file).isEmpty || !file.exists() || !file.isFile) {
        Left("CSV file is missing")

      } else if (file.length() == 0) {
        Left("CSV file is empty")

      } else {
        readAndValidateCsv(file)
      }
    }

    private def readAndValidateCsv(file: File): Either[String, Seq[FraudEmailPayload]] = {
      try {
        val reader = Files.newBufferedReader(file.toPath, StandardCharsets.UTF_8)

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
                .map(_.trim.toLowerCase)
                .toSeq

            validateHeaders(actualHeaders).flatMap { _ =>
              val records = parser.getRecords.asScala.toSeq

              if (records.isEmpty) {
                Left("CSV contains headers but no data")
              } else {
                validateRecords(records, actualHeaders)
              }
            }

          } finally {
            parser.close()
          }

        } finally {
          reader.close()
        }

      } catch {
        case ex: Exception =>
          Left(s"Unable to read CSV: ${ex.getMessage}")
      }
    }

    private def validateHeaders(actualHeaders: Seq[String]): Either[String, Unit] = {

      if (actualHeaders.isEmpty) {
        Left("CSV headers are missing")

      } else if (
        actualHeaders.distinct.size != actualHeaders.size
      ) {
        Left("CSV contains duplicate headers")

      } else {
        val missingHeaders =
          expectedHeaders.diff(actualHeaders)

        if (missingHeaders.nonEmpty) {
          Left(
            s"Required headers missing: ${missingHeaders.mkString(", ")}"
          )
        } else {
          Right(())
        }
      }
    }

    private def validateRecords(records: Seq[CSVRecord], headers: Seq[String]): Either[String, Seq[FraudEmailPayload]] = {

      val validatedUsers = records.zipWithIndex.map {
          case (record, index) =>

            val rowNumber = index + 2

            if (record.size() != headers.size) {
              Left(
                s"Invalid number of columns at row $rowNumber"
              )
            } else {

              val nino = record.get("nino").trim
              val sautr = record.get("utr").trim
              val email = record.get("email").trim
                println("=========== inside after getting record=========")
              if(nino.nonEmpty && sautr.nonEmpty && email.nonEmpty) {
                Right(
                  FraudEmailPayload(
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

      validatedUsers.collectFirst {
        case Left(error) => error
      } match {
        case Some(error) => Left(error)
        case None =>
          Right(
            validatedUsers.collect {
              case Right(fraudEmailPayload) => fraudEmailPayload
            }
          )
      }
    }

}
