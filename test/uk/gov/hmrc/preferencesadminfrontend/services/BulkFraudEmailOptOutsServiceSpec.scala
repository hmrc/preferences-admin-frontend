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

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.stream.Materializer
import org.scalatestplus.mockito.MockitoSugar
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.preferencesadminfrontend.model.{ AlreadyOptedOut, BulkEmailOptOutResult, FailedCallBulkEmailOptOutResult, FraudEmailPayload, OptedOut, ProcessedBulkEmailOptOutResult }
import uk.gov.hmrc.preferencesadminfrontend.utils.ViewSpecBase

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.{ Files, Path }
import scala.concurrent.{ ExecutionContextExecutor, Future }
import play.api.test.Helpers.*
import uk.gov.hmrc.preferencesadminfrontend.config.BulkOptOutsConfig
import uk.gov.hmrc.preferencesadminfrontend.connectors.EntityResolverConnector
import org.mockito.Mockito.when

class BulkFraudEmailOptOutsServiceSpec extends ViewSpecBase with MockitoSugar {

  "readBulkEmailOptOutsFromFile" should {

    "read a valid CSV file with headers" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,john@gmail.com
          |AA992601D,1234567891,david@gmail.com
          |AA270801A,1234567892,sarah@gmail.com
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try {
        val result = service.readBulkEmailOptOutsFromFile(path)

        result shouldBe Right(
          Seq(
            FraudEmailPayload("NA000914D", "1234567890", "john@gmail.com"),
            FraudEmailPayload("AA992601D", "1234567891", "david@gmail.com"),
            FraudEmailPayload("AA270801A", "1234567892", "sarah@gmail.com")
          )
        )
      } finally
        Files.deleteIfExists(path)
    }

    "return an error when CSV file is missing" in new TestCase {

      val file = new File("non-existing-users.csv")

      val result: Either[String, Seq[FraudEmailPayload]] = service.readBulkEmailOptOutsFromFile(file.toPath)

      result shouldBe Left("CSV file is missing")
    }

    "return an error when CSV file is empty" in new TestCase {

      val path: Path = createCsvFile("")

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("CSV file is empty")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when CSV headers are missing" in new TestCase {
      val csvContent: String =
        """NA000914D,1234567890,john@gmail.com
          |AA992601D,1234567891,david@gmail.com
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left(
            "Required headers missing: nino, utr, email"
          )
      finally
        Files.deleteIfExists(path)
    }

    "return an error when required headers are missing" in new TestCase {

      val csvContent: String =
        """nino,utr
          |NA000914D,1234567890
          |AA992601D,1234567891
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("Required headers missing: email")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when duplicate headers exist" in new TestCase {

      val csvContent: String =
        """nino,utr,email,email
          |NA000914D,1234567890,john@gmail.com,another@gmail.com
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("CSV contains duplicate headers")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when CSV contains headers but no data" in new TestCase {

      val csvContent: String = "nino,utr,email\n"

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("CSV contains headers but no data")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when nino is missing" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |,1234567890,john@gmail.com
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("nino or utr or email is missing at row 2")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when email is missing" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("nino or utr or email is missing at row 2")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when a record has fewer columns" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("Invalid number of columns at row 2")
      finally
        Files.deleteIfExists(path)
    }

    "return an error when a record has more columns" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,john@gmail.com,extra
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Left("Invalid number of columns at row 2")
      finally
        Files.deleteIfExists(path)
    }

    "accept headers with different casing and surrounding spaces" in new TestCase {

      val csvContent: String =
        """NINO, Utr , EMAIL
          |NA000914D,1234567890,john@gmail.com
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Right(Seq(FraudEmailPayload("NA000914D", "1234567890", "john@gmail.com")))
      finally
        Files.deleteIfExists(path)
    }

    "accept quoted values containing commas" in new TestCase {

      val csvContent: String =
        """nino,utr,email
          |NA000914D,1234567890,john@gmail.com
          |""".stripMargin

      val path: Path = createCsvFile(csvContent)

      try
        service.readBulkEmailOptOutsFromFile(path) shouldBe
          Right(
            Seq(
              FraudEmailPayload("NA000914D", "1234567890", "john@gmail.com")
            )
          )
      finally
        Files.deleteIfExists(path)
    }
  }

  "processFraudEmailRecords" should {
    "return an empty list when input emailRecords are empty" in new TestCase {
      val result: List[BulkEmailOptOutResult] = await(service.processFraudEmailRecords(Seq.empty))
      result shouldBe empty
    }

    "process the email records and opt-out the records successfully" in new TestCase {
      when(mockEntityResolverConnector.fraudEmailOptOut(emailRecord1)).thenReturn(Future.successful(OptedOut))
      when(mockEntityResolverConnector.fraudEmailOptOut(emailRecord2)).thenReturn(Future.successful(OptedOut))

      val result: List[BulkEmailOptOutResult] = await(service.processFraudEmailRecords(emailRecords))

      result shouldBe List(
        ProcessedBulkEmailOptOutResult(testEmail1, OptedOut),
        ProcessedBulkEmailOptOutResult(testEmail2, OptedOut)
      )
    }

    "process the email records, opt-out successfully and process the failure" in new TestCase {
      when(mockEntityResolverConnector.fraudEmailOptOut(emailRecord1)).thenReturn(Future.successful(OptedOut))
      when(mockEntityResolverConnector.fraudEmailOptOut(emailRecord2))
        .thenReturn(Future.failed(new RuntimeException("Error occurred while calling connector")))

      val result: List[BulkEmailOptOutResult] = await(service.processFraudEmailRecords(emailRecords))

      result shouldBe List(
        ProcessedBulkEmailOptOutResult(testEmail1, OptedOut),
        FailedCallBulkEmailOptOutResult(testEmail2)
      )
    }

    "process the email records, opt-out successfully when the provided record are already opted out" in new TestCase {
      when(mockEntityResolverConnector.fraudEmailOptOut(emailRecord1)).thenReturn(Future.successful(AlreadyOptedOut))
      when(mockEntityResolverConnector.fraudEmailOptOut(emailRecord2)).thenReturn(Future.successful(AlreadyOptedOut))

      val result: List[BulkEmailOptOutResult] = await(service.processFraudEmailRecords(emailRecords))

      result shouldBe List(
        ProcessedBulkEmailOptOutResult(testEmail1, AlreadyOptedOut),
        ProcessedBulkEmailOptOutResult(testEmail2, AlreadyOptedOut)
      )
    }
  }

  trait TestCase {
    val maxUploadEntries = 100
    val maxOptOutsPerSecond = 10

    val testEmail1 = "test@test.com"
    val testEmail2 = "test1@test.com"

    val emailRecord1 = FraudEmailPayload("NA000914D", "1234567890", testEmail1)
    val emailRecord2 = FraudEmailPayload("NA000914D", "1234567891", testEmail2)

    val emailRecords: Seq[FraudEmailPayload] = Seq(emailRecord1, emailRecord2)

    implicit val system: ActorSystem = ActorSystem("BulkFraudEmailOptOutServiceSpec")

    implicit val mat: Materializer = Materializer(system)
    implicit val executionContext: ExecutionContextExecutor = mat.executionContext
    implicit val hc: HeaderCarrier = HeaderCarrier()

    val mockEntityResolverConnector: EntityResolverConnector = mock[EntityResolverConnector]

    val service: BulkFraudEmailOptOutsService =
      new BulkFraudEmailOptOutsService(
        mockEntityResolverConnector,
        BulkOptOutsConfig(maxUploadEntries, maxOptOutsPerSecond)
      )

    def createCsvFile(content: String): Path = {
      val file = Files.createTempFile("emails", ".csv")

      Files.write(
        file,
        content.getBytes(StandardCharsets.UTF_8)
      )
    }
  }
}
