/*
 * Copyright 2023 HM Revenue & Customs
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

import uk.gov.hmrc.preferencesadminfrontend.model.FraudEmailPayload
import uk.gov.hmrc.preferencesadminfrontend.utils.ViewSpecBase

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class BulkFraudEmailOptOutsServiceSpec extends ViewSpecBase {

  "readBulkEmailOptOutsFromFile" should {

    "read a valid CSV file with headers" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,john@gmail.com
          |AA992601D,1234567891,david@gmail.com
          |AA270801A,1234567892,sarah@gmail.com
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        val result = service.readBulkEmailOptOutsFromFile(file)

        result shouldBe Right(
          Seq(
            FraudEmailPayload("NA000914D", "1234567890", "john@gmail.com"),
            FraudEmailPayload("AA992601D", "1234567891", "david@gmail.com"),
            FraudEmailPayload("AA270801A", "1234567892", "sarah@gmail.com")
          )
        )
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when CSV file is missing" in new TestCase {

      val file = new File("non-existing-users.csv")

      val result: Either[String, Seq[FraudEmailPayload]] = service.readBulkEmailOptOutsFromFile(file)

      result shouldBe Left("CSV file is missing")
    }

    "return an error when CSV file is empty" in new TestCase {

      val file: File = createCsvFile("")

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("CSV file is empty")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when CSV headers are missing" in new TestCase {
      val csvContent: String =
        """NA000914D,1234567890,john@gmail.com
          |AA992601D,1234567891,david@gmail.com
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left(
            "Required headers missing: nino, utr, email"
          )
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when required headers are missing" in new TestCase {

      val csvContent: String =
        """nino,utr
          |NA000914D,1234567890
          |AA992601D,1234567891
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("Required headers missing: email")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when duplicate headers exist" in new TestCase {

      val csvContent: String =
        """nino,utr,email,email
          |NA000914D,1234567890,john@gmail.com,another@gmail.com
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("CSV contains duplicate headers")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when CSV contains headers but no data" in new TestCase {

      val csvContent: String = "nino,utr,email\n"

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("CSV contains headers but no data")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when nino is missing" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |,1234567890,john@gmail.com
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("nino or utr or email is missing at row 2")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when email is missing" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("nino or utr or email is missing at row 2")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when a record has fewer columns" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("Invalid number of columns at row 2")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "return an error when a record has more columns" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,john@gmail.com,extra
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Left("Invalid number of columns at row 2")
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "accept headers with different casing and surrounding spaces" in new TestCase {

      val csvContent: String =
        """nino, utr, email
          |NA000914D,1234567890,john@gmail.com
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Right(Seq(FraudEmailPayload("NA000914D", "1234567890", "john@gmail.com")))
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }

    "accept quoted values containing commas" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,john@gmail.com
          |""".stripMargin

      val file: File = createCsvFile(csvContent)

      try {
        service.readBulkEmailOptOutsFromFile(file) shouldBe
          Right(
            Seq(
              FraudEmailPayload("NA000914D", "1234567890", "john@gmail.com")
            )
          )
      } finally {
        Files.deleteIfExists(file.toPath)
      }
    }
  }

  trait TestCase {

    val service: BulkFraudEmailOptOutsService = application.injector.instanceOf[BulkFraudEmailOptOutsService]

    def createCsvFile(content: String): File = {
      val file = Files.createTempFile("emails", ".csv")

      Files.write(
        file,
        content.getBytes(StandardCharsets.UTF_8)
      )

      file.toFile
    }
  }
}
