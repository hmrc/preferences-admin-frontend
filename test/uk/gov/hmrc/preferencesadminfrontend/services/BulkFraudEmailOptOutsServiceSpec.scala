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

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.stream.Materializer
import org.mockito.Mockito.when
import org.mongodb.scala.bson.ObjectId
import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.time.{ Millis, Seconds, Span }
import org.scalatestplus.mockito.MockitoSugar
import play.api.test.Helpers.*
import uk.gov.hmrc.http.{ HeaderCarrier, HttpResponse }
import uk.gov.hmrc.preferencesadminfrontend.config.BulkOptOutsConfig
import uk.gov.hmrc.preferencesadminfrontend.connectors.EntityResolverConnector
import uk.gov.hmrc.preferencesadminfrontend.model.*
import uk.gov.hmrc.preferencesadminfrontend.model.EmailRemovalStatus.NotStarted
import uk.gov.hmrc.preferencesadminfrontend.utils.ViewSpecBase

import java.nio.charset.StandardCharsets
import java.nio.file.{ Files, Path, Paths }
import org.mockito.ArgumentMatchers.*

import scala.concurrent.{ ExecutionContextExecutor, Future }

class BulkFraudEmailOptOutsServiceSpec extends ViewSpecBase with MockitoSugar with ScalaFutures with BeforeAndAfterAll {

  implicit val system: ActorSystem = ActorSystem("BulkFraudEmailOptOutServiceSpec")
  implicit val mat: Materializer = Materializer(system)
  implicit val executionContext: ExecutionContextExecutor = mat.executionContext
  implicit val hc: HeaderCarrier = HeaderCarrier()

  "readBulkEmailOptOutsFromFile" should {

    "fail the Future" when {
      "the file does not exist" in new TestCase {
        val missing: Path = Paths.get("this-file-does-not-exist.csv")

        service.readBulkEmailOptOutsFromFile(missing).failed.futureValue
      }
    }

    "parse valid rows when headers are in the order nino,utr,email" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |NA000914D,1234567890,john@gmail.com
                                                          |AA992601D,1234567891,david@gmail.com
                                                          |AA270801A,1234567892,sarah@gmail.com
                                                          |""".stripMargin)

      result.errors shouldBe empty
      result.emailRecords shouldBe List(
        FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com"),
        FraudEmailRecord("AA992601D", "1234567891", "david@gmail.com"),
        FraudEmailRecord("AA270801A", "1234567892", "sarah@gmail.com")
      )
    }

    "parse valid rows irrespective of header order" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""email,utr,nino
                                                          |john@gmail.com,1234567890,NA000914D
                                                          |""".stripMargin)

      result.errors shouldBe empty
      result.emailRecords shouldBe List(FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com"))
    }

    "match headers case-insensitively and in surrounding whitespace" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse(""" Nino , UTR,Email
                                                          |NA000914D,1234567890,john@gmail.com
                                                          |""".stripMargin)

      result.errors shouldBe empty
      result.emailRecords shouldBe List(FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com"))
    }

    "strip a UTF-8 BOM from the first header" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("\uFEFFnino,utr,email\nNA000914D,1234567890,john@gmail.com\n")

      result.errors shouldBe empty
      result.emailRecords shouldBe List(FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com"))
    }

    "in extra columns" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""id,nino,phone,utr,email
                                                          |1,NA000914D,555-0100,1234567890,john@gmail.com
                                                          |""".stripMargin)

      result.errors shouldBe empty
      result.emailRecords shouldBe List(FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com"))
    }

    "trim whitespace around values" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |  NA000914D , 1234567890 ,  john@gmail.com
                                                          |""".stripMargin)

      result.emailRecords shouldBe List(FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com"))
    }

    "skip blank lines" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("nino,utr,email\n\nNA000914D,1234567890,john@gmail.com\n\n")

      result.errors shouldBe empty
      result.emailRecords.map(_.nino) shouldBe List("NA000914D")
    }

    "return no people and no errors for a header-only file" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("nino,utr,email\n")

      result.emailRecords shouldBe empty
      result.errors shouldBe empty
    }
  }

  "header validation by readBulkEmailOptOutsFromFile" should {

    "report missing header columns" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr
                                                          |NA000914D,1234567890
                                                          |""".stripMargin)

      result.emailRecords shouldBe empty
      result.errors shouldBe List("header: missing columns: email (found: nino, utr)")
    }

    "report duplicate header columns" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,nino,utr,email
                                                          |NA000914D,NA000914D,1234567890,john@gmail.com
                                                          |""".stripMargin)

      result.emailRecords shouldBe empty
      result.errors shouldBe List("header: duplicate columns: nino")
    }

    "report an empty file" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("")

      result.emailRecords shouldBe empty
      result.errors shouldBe List("header: file is empty, no header row")
    }

    "not process any data rows when the header is invalid" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr
                                                          |,
                                                          |,
                                                          |""".stripMargin)

      result.errors should have size 1
      result.errors.head should startWith("header:")
    }
  }

  "row validation by readBulkEmailOptOutsFromFile" should {

    "report an empty nino with the field nino first" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |,1234567890,john@gmail.com
                                                          |""".stripMargin)

      result.emailRecords shouldBe empty
      result.errors shouldBe List("nino: value is empty (line 2)")
    }

    "report an empty utr" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |NA000914D,,john@gmail.com
                                                          |""".stripMargin)

      result.errors shouldBe List("utr: value is empty (line 2)")
    }

    "treat whitespace-only values as empty" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |   ,1234567890,john@gmail.com
                                                          |""".stripMargin)

      result.errors shouldBe List("nino: value is empty (line 2)")
    }

    "report an invalid email" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |NA000914D,1234567890,not-an-email
                                                          |""".stripMargin)

      result.errors shouldBe List("email: invalid email 'not-an-email' (line 2)")
    }

    "report an empty email as empty, not invalid" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |NA000914D,1234567890,
                                                          |""".stripMargin)

      result.errors shouldBe List("email: value is empty (line 2)")
    }

    "combine all problems of one row into a single error string" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |,,not-an-email
                                                          |""".stripMargin)

      result.emailRecords shouldBe empty
      result.errors shouldBe List(
        "nino: value is empty; utr: value is empty; email: invalid email 'not-an-email' (line 2)"
      )
    }

    "report a missing column when a row is too short" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |NA000914D,1234567890
                                                          |""".stripMargin)

      result.emailRecords shouldBe empty
      result.errors should have size 1
      result.errors.head should startWith("email: column is missing")
      result.errors.head should endWith("(line 2)")
    }

    "keep valid rows and report the invalid ones with correct line numbers" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |NA000914D,1234567890,john@gmail.com
                                                          |,,not-an-email
                                                          |AA992601D,,david@gmail.com
                                                          |""".stripMargin)

      result.emailRecords shouldBe List(
        FraudEmailRecord("NA000914D", "1234567890", "john@gmail.com")
      )

      result.errors shouldBe List(
        "nino: value is empty; utr: value is empty; email: invalid email 'not-an-email' (line 3)",
        "utr: value is empty (line 4)"
      )
    }

    "do not produce any errors if it has only blank lines" in new TestCase {
      val result: ParsedFraudEmailRecordsResult = parse("""nino,utr,email
                                                          |,,
                                                          |,,
                                                          |""".stripMargin)

      result.errors should have size 0
      result.emailRecords should have size 0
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
      when(mockEntityResolverConnector.saveFraudEmailRecord(bulkEmailRemoval1))
        .thenReturn(Future.successful(HttpResponse(status = OK)))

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

  "saveFraudEmailRecord" should {
    "create the record successfully" in new TestCase {
      when(mockEntityResolverConnector.saveFraudEmailRecord(any)(any, any))
        .thenReturn(Future.successful(HttpResponse(status = OK)))

      val result: Seq[Future[Unit]] = service.saveFraudEmailRecord(testEmail1, Seq(emailRecord1))
      result.foreach { res =>
        await(res) shouldBe ()
      }
    }

    "log the error and return the unit when error occurrs while creating the record" in new TestCase {
      when(mockEntityResolverConnector.saveFraudEmailRecord(any)(any, any))
        .thenReturn(Future.successful(HttpResponse(status = INTERNAL_SERVER_ERROR)))

      val result: Seq[Future[Unit]] = service.saveFraudEmailRecord(testEmail1, Seq(emailRecord1))
      result.foreach { res =>
        await(res) shouldBe ()
      }
    }
  }

  override implicit val patienceConfig: PatienceConfig = {
    val timeOutInSeconds = 10
    val timeIntervalInMilliSeconds = 10

    PatienceConfig(timeout = Span(timeOutInSeconds, Seconds), interval = Span(timeIntervalInMilliSeconds, Millis))
  }

  override protected def afterAll(): Unit = {
    system.terminate()
    super.afterAll()
  }

  trait TestCase {
    val maxUploadEntries = 100
    val maxOptOutsPerSecond = 10

    val ninoStr1 = "NA000914D"

    val sautrStr1 = "1234567890"
    val sautrStr2 = "1234567891"

    val testEmail1 = "test@test.com"
    val testEmail2 = "test1@test.com"

    val emailRecord1 = FraudEmailRecord(ninoStr1, "1234567890", testEmail1)
    val emailRecord2 = FraudEmailRecord(ninoStr1, "1234567891", testEmail2)

    val emailRecords: Seq[FraudEmailRecord] = Seq(emailRecord1, emailRecord2)

    val bulkEmailRemoval1 = BulkEmailRemoval(
      _id = new ObjectId(),
      nino = ninoStr1,
      sautr = sautrStr1,
      emailId = testEmail1,
      status = NotStarted,
      uploadedUserId = testEmail1
    )

    val bulkEmailRemoval2 = BulkEmailRemoval(
      _id = new ObjectId(),
      nino = ninoStr1,
      sautr = sautrStr1,
      emailId = testEmail2,
      status = NotStarted,
      uploadedUserId = testEmail2
    )

    val mockEntityResolverConnector: EntityResolverConnector = mock[EntityResolverConnector]

    val service: BulkFraudEmailOptOutsService =
      new BulkFraudEmailOptOutsService(
        mockEntityResolverConnector,
        BulkOptOutsConfig(maxUploadEntries, maxOptOutsPerSecond)
      )

    def createCsvFile(content: String): Path = {
      val path = Files.createTempFile("emails", ".csv")

      Files.write(
        path,
        content.getBytes(StandardCharsets.UTF_8)
      )

      path.toFile.deleteOnExit()
      path
    }

    def parse(content: String): ParsedFraudEmailRecordsResult =
      service.readBulkEmailOptOutsFromFile(createCsvFile(content)).futureValue
  }
}
