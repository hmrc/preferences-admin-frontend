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
import org.apache.pekko.stream.Materializer
import org.apache.pekko.util.ByteString
import org.scalatest.concurrent.ScalaFutures
import org.scalatestplus.mockito.MockitoSugar
import org.scalatestplus.play.PlaySpec
import org.scalatestplus.play.guice.GuiceOneAppPerSuite
import play.api.{ Application, inject }
import play.api.http.*
import play.api.i18n.MessagesApi
import play.api.inject.guice.GuiceApplicationBuilder
import play.api.mvc.{ DefaultActionBuilder, MessagesControllerComponents, MultipartFormData, Result }
import play.api.test.CSRFTokenHelper.CSRFFRequestHeader
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.auth.core.AuthConnector
import uk.gov.hmrc.play.bootstrap.config.ServicesConfig
import uk.gov.hmrc.preferencesadminfrontend.auth.FakeStrideAuth
import uk.gov.hmrc.preferencesadminfrontend.config.{ AppConfig, BulkOptOutsConfig }
import uk.gov.hmrc.preferencesadminfrontend.utils.SpecBase
import uk.gov.hmrc.preferencesadminfrontend.views.html.bulkEmailRemoval.{ bulk_email_removal_confirmation, bulk_email_removal_home }

import scala.concurrent.{ ExecutionContext, Future }
import play.api.libs.Files.{ SingletonTemporaryFileCreator, TemporaryFile }
import play.api.libs.streams.Accumulator
import play.api.mvc.MultipartFormData.FilePart
import uk.gov.hmrc.preferencesadminfrontend.services.BulkFraudEmailOptOutsService
import uk.gov.hmrc.preferencesadminfrontend.views.messages.BulkUploadErrorMessages

import java.net.URL
import java.nio.file.{ Files, Path, Paths, StandardCopyOption }
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import uk.gov.hmrc.http.{ HeaderCarrier, HttpResponse }
import uk.gov.hmrc.preferencesadminfrontend.connectors.EntityResolverConnector
import uk.gov.hmrc.preferencesadminfrontend.model.OptedOut

class BulkEmailRemovalControllerSpec
    extends PlaySpec with GuiceOneAppPerSuite with SpecBase with MockitoSugar with ScalaFutures {

  "showPage /bulk-email-removal" should {
    "return 200" in new TestCase {
      val result = bulkEmailRemovalController.showPage()(FakeRequest("GET", "/bulk-email-removal").withCSRFToken)
      status(result) mustBe Status.OK
    }

    "return HTML" in new TestCase {
      val result = bulkEmailRemovalController.showPage()(FakeRequest("GET", "/bulk-email-removal").withCSRFToken)
      contentType(result) mustBe Some("text/html")
      charset(result) mustBe Some("utf-8")
    }
  }

  "uploadBulkEmailsAndProcess (POST /bulk-email-removal/confirmation)" should {
    val fakeRequest =
      FakeRequest("POST", routes.BulkEmailRemovalController.uploadBulkEmailsAndProcess().url).withCSRFToken

    "return 400 when form binding fails" in new TestCase {
      val result: Accumulator[ByteString, Result] = bulkEmailRemovalController.uploadBulkEmailsAndProcess()(fakeRequest)

      status(result) mustBe BAD_REQUEST
    }

    "return 200 but display no entries were found if file was empty" in new TestCase {
      val formData = MultipartFormData[TemporaryFile](
        dataParts = Map.empty,
        files = Seq(),
        badParts = Seq.empty
      )

      val result: Future[Result] =
        bulkEmailRemovalController.uploadBulkEmailsAndProcess()(fakeRequest.withBody(formData))

      status(result) mustBe OK
      val body: String = contentAsString(result)

      body must include(BulkUploadErrorMessages.noCsvFileSelected)
    }

    "return 200 and opted out email when file has one entry and is processed successfully" in new TestCase {

      val resource: URL = getClass.getResource("/csvs/fraudEmails.csv")
      val sourcePath: Path = Paths.get(resource.toURI)

      val temporaryFile: TemporaryFile = SingletonTemporaryFileCreator.create("test-upload-", ".csv")

      Files.copy(
        sourcePath,
        temporaryFile.path,
        StandardCopyOption.REPLACE_EXISTING
      )

      val filePart: FilePart[TemporaryFile] = FilePart(
        key = "csvFile",
        filename = "fraudEmails.csv",
        contentType = Some("text/csv"),
        ref = temporaryFile
      )

      try {
        val formData = MultipartFormData[TemporaryFile](
          dataParts = Map.empty,
          files = Seq(filePart),
          badParts = Seq.empty
        )

        when(mockEntityResolver.saveFraudEmailRecord(any)(any, any))
          .thenReturn(Future.successful(HttpResponse(status = OK)))

        when(mockEntityResolver.fraudEmailOptOut(any)(any, any)).thenReturn(Future.successful(OptedOut))
        when(mockEntityResolver.updateFraudEmailRecord(any)(any, any)).thenReturn(Future.successful(HttpResponse(OK)))

        val result: Future[Result] =
          bulkEmailRemovalController.uploadBulkEmailsAndProcess()(fakeRequest.withBody(formData))

        status(result) mustBe OK
        val body: String = contentAsString(result)

        body must include("Successfully opted out 1 records")
      } finally {
        val tempPath: Path = filePart.ref.path

        SingletonTemporaryFileCreator.delete(filePart.ref)

        Files.exists(tempPath) mustBe false
      }
    }

    "return 200 and opted out email when file has one entry and is processed successfully but saving of email record fails" in new TestCase {

      val resource: URL = getClass.getResource("/csvs/fraudEmails.csv")
      val sourcePath: Path = Paths.get(resource.toURI)

      val temporaryFile: TemporaryFile = SingletonTemporaryFileCreator.create("test-upload-", ".csv")

      Files.copy(
        sourcePath,
        temporaryFile.path,
        StandardCopyOption.REPLACE_EXISTING
      )

      val filePart: FilePart[TemporaryFile] = FilePart(
        key = "csvFile",
        filename = "fraudEmails.csv",
        contentType = Some("text/csv"),
        ref = temporaryFile
      )

      try {
        val formData = MultipartFormData[TemporaryFile](
          dataParts = Map.empty,
          files = Seq(filePart),
          badParts = Seq.empty
        )

        when(mockEntityResolver.saveFraudEmailRecord(any)(any, any))
          .thenReturn(Future.failed(RuntimeException("error occurred")))

        when(mockEntityResolver.fraudEmailOptOut(any)(any, any)).thenReturn(Future.successful(OptedOut))

        when(mockEntityResolver.updateFraudEmailRecord(any)(any, any))
          .thenReturn(Future.successful(HttpResponse(NOT_FOUND)))

        val result: Future[Result] =
          bulkEmailRemovalController.uploadBulkEmailsAndProcess()(fakeRequest.withBody(formData))

        status(result) mustBe OK
        val body: String = contentAsString(result)

        body must include("Successfully opted out 1 records")
      } finally {
        val tempPath: Path = filePart.ref.path

        SingletonTemporaryFileCreator.delete(filePart.ref)

        Files.exists(tempPath) mustBe false
      }
    }

    "return 200 with no opted out emails when file has one entry but exception occurs while calling entity resolver" in new TestCase {
      val resource: URL = getClass.getResource("/csvs/fraudEmails.csv")
      val sourcePath: Path = Paths.get(resource.toURI)

      val temporaryFile: TemporaryFile = SingletonTemporaryFileCreator.create("test-upload-", ".csv")

      Files.copy(
        sourcePath,
        temporaryFile.path,
        StandardCopyOption.REPLACE_EXISTING
      )

      val filePart: FilePart[TemporaryFile] = FilePart(
        key = "csvFile",
        filename = "fraudEmails.csv",
        contentType = Some("text/csv"),
        ref = temporaryFile
      )

      try {
        val formData = MultipartFormData[TemporaryFile](
          dataParts = Map.empty,
          files = Seq(filePart),
          badParts = Seq.empty
        )

        when(mockEntityResolver.saveFraudEmailRecord(any)(any, any))
          .thenReturn(Future.successful(HttpResponse(status = OK)))

        when(mockEntityResolver.fraudEmailOptOut(any)(any, any))
          .thenReturn(Future.failed(new RuntimeException("Exception occurred while calling entity resolver")))

        when(mockEntityResolver.updateFraudEmailRecord(any)(any, any))
          .thenReturn(Future.successful(HttpResponse(status = OK)))

        val result: Future[Result] =
          bulkEmailRemovalController.uploadBulkEmailsAndProcess()(fakeRequest.withBody(formData))

        status(result) mustBe OK
        val body: String = contentAsString(result)

        body must include("Successfully opted out 0 records")
      } finally {
        val tempPath: Path = filePart.ref.path

        SingletonTemporaryFileCreator.delete(filePart.ref)

        Files.exists(tempPath) mustBe false
      }
    }
  }

  trait TestCase {
    private val maxEntries = 100
    private val maxOptOutsPerSec = 10

    val mockEntityResolver: EntityResolverConnector = mock[EntityResolverConnector]

    implicit lazy val app: Application =
      GuiceApplicationBuilder()
        .overrides(inject.bind[EntityResolverConnector].toInstance(mockEntityResolver))
        .build()

    implicit lazy val materializer: Materializer = app.materializer
    implicit val messagesApi: MessagesApi = app.injector.instanceOf[MessagesApi]
    implicit val servicesConfig: ServicesConfig = app.injector.instanceOf[ServicesConfig]
    implicit val system: ActorSystem = ActorSystem("BulkEmailRemovalControllerSpec")
    implicit val hc: HeaderCarrier = HeaderCarrier()
    implicit lazy val ec: ExecutionContext = app.injector.instanceOf[ExecutionContext]

    protected lazy val authConnector: AuthConnector = MockitoSugar.mock[AuthConnector]

    val defaultActionBuilder: DefaultActionBuilder = app.injector.instanceOf[DefaultActionBuilder]
    val strideAuth = new FakeStrideAuth(authConnector, servicesConfig, defaultActionBuilder)

    val homeView: bulk_email_removal_home = app.injector.instanceOf[bulk_email_removal_home]
    val confirmationView: bulk_email_removal_confirmation = app.injector.instanceOf[bulk_email_removal_confirmation]

    val mcc: MessagesControllerComponents = stubMessagesControllerComponents()
    implicit val appConfig: AppConfig = app.injector.instanceOf[AppConfig]

    val bulkOptOutsConfig = BulkOptOutsConfig(maxEntries, maxOptOutsPerSec)
    val service: BulkFraudEmailOptOutsService = new BulkFraudEmailOptOutsService(mockEntityResolver, bulkOptOutsConfig)

    val bulkEmailRemovalController: BulkEmailRemovalController =
      new BulkEmailRemovalController(homeView, confirmationView, strideAuth, service, mcc)
  }
}
