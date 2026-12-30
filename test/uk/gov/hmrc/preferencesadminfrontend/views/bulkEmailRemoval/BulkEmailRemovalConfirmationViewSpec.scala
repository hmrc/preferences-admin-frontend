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

package uk.gov.hmrc.preferencesadminfrontend.views.bulkEmailRemoval

import org.jsoup.Jsoup
import org.jsoup.nodes.{ Document, Element }
import play.api.mvc.AnyContentAsEmpty
import play.api.test.FakeRequest
import uk.gov.hmrc.preferencesadminfrontend.utils.ViewSpecBase
import uk.gov.hmrc.preferencesadminfrontend.views.html.bulkEmailRemoval.{ bulk_email_removal_confirmation, bulk_email_removal_home }

class BulkEmailRemovalConfirmationViewSpec extends ViewSpecBase {

  "view" should {
    "display correct contents" when {
      "successfullyOptedOutEmails is not empty" in new TestCase {
        implicit val viewAsDoc: Document =
          Jsoup.parse(bulkEmailRemovalConfirmationView.apply(bulkRemovedEmailList).body)

        shouldContainCorrectTitle()
        shouldContainCorrectHeading()
        shouldContainCorrectParagraphText(bulkRemovedEmailList)
        shouldContainCorrectStartAgainLink()
      }

      "successfullyOptedOutEmails is empty" in new TestCase {
        implicit val viewAsDoc: Document =
          Jsoup.parse(bulkEmailRemovalConfirmationView.apply(List.empty).body)

        shouldContainCorrectTitle()
        shouldContainCorrectHeading()
        shouldContainCorrectParagraphText(List.empty)
        shouldContainCorrectStartAgainLink()
      }
    }
  }

  private def shouldContainCorrectTitle(implicit view: Document) =
    view.title() shouldBe "Bulk Email Removal Confirmation"

  private def shouldContainCorrectHeading(implicit view: Document) =
    view.getElementsByTag("h1").text() shouldBe "File Upload Confirmation"

  private def shouldContainCorrectParagraphText(inputList: List[String])(implicit view: Document) = {
    val expectedResult = if (inputList.nonEmpty) {
      "Successfully opted out 1 records"
    } else {
      "The file has been accepted for processing"
    }

    view.getElementsByTag("p").text() shouldBe expectedResult
  }

  private def shouldContainCorrectStartAgainLink(implicit view: Document) = {
    val link: Element = view.getElementById("upload-new-csv-file")
    link.text() shouldBe "Upload new CSV file"
    link.attribute("href").getValue shouldBe "/paperless/admin/bulk-email-removal"
  }

  trait TestCase {
    val bulkRemovedEmailList: List[String] = List("test@test.com")
    implicit val request: FakeRequest[AnyContentAsEmpty.type] = FakeRequest()

    val bulkEmailRemovalConfirmationView: bulk_email_removal_confirmation =
      app.injector.instanceOf[bulk_email_removal_confirmation]
  }
}
