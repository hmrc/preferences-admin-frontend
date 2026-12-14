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
import org.jsoup.select.Elements
import play.api.mvc.AnyContentAsEmpty
import play.api.test.FakeRequest
import uk.gov.hmrc.preferencesadminfrontend.utils.ViewSpecBase
import uk.gov.hmrc.preferencesadminfrontend.views.html.bulkEmailRemoval.bulk_email_removal_home
import uk.gov.hmrc.preferencesadminfrontend.views.messages.BulkUploadErrorMessages

class BulkEmailRemovalHomeViewSpec extends ViewSpecBase {

  "view" should {
    "display correct contents" when {

      "uploaded file has entries" in new TestCase {
        implicit val viewAsDoc: Document = Jsoup.parse(homeView.apply().body)

        shouldContainCorrectTitle()
        shouldContainCorrectHeading()
        shouldContainCorrectCsvLabel()
        shouldContainCorrectActionButton()
        shouldContainInputFileButtonWithFileTypeCsv()
        shouldNotDisplayTheErrorMessageForNoEntries()
      }

      "uploaded file has no entries" in new TestCase {
        implicit val viewAsDoc: Document = Jsoup.parse(homeView.apply(Some(BulkUploadErrorMessages.noEntryFound)).body)

        shouldContainCorrectTitle()
        shouldContainCorrectHeading()
        shouldContainCorrectCsvLabel()
        shouldContainCorrectActionButton()
        shouldContainInputFileButtonWithFileTypeCsv()
        shouldDisplayCorrectErrorMessageWithWarningText(BulkUploadErrorMessages.noEntryFound)
      }

      "uploaded file has missing headers" in new TestCase {
        implicit val viewAsDoc: Document = Jsoup.parse(homeView.apply(Some("CSV headers are missing")).body)

        shouldContainCorrectTitle()
        shouldContainCorrectHeading()
        shouldContainCorrectCsvLabel()
        shouldContainCorrectActionButton()
        shouldContainInputFileButtonWithFileTypeCsv()
        shouldDisplayCorrectErrorMessageWithWarningText("CSV headers are missing")
      }
    }
  }

  private def shouldContainCorrectTitle(implicit view: Document) =
    view.title() shouldBe "Bulk Email Removal Home"

  private def shouldContainCorrectHeading(implicit view: Document) =
    view.getElementsByTag("h1").text() shouldBe "Fraud Email Bulk Opt Out"

  private def shouldContainCorrectCsvLabel(implicit view: Document) =
    view.getElementsByTag("label").text() shouldBe "Upload a CSV file for Bulk Fraud Email Opt Outs"

  private def shouldContainCorrectActionButton(implicit view: Document) =
    view.getElementById("upload-and-process").text() shouldBe "Upload and Process"

  private def shouldContainInputFileButtonWithFileTypeCsv(implicit view: Document) = {
    val inputFileComponent: Element = view.getElementById("csv-upload")

    val allowedFileType: String = inputFileComponent.attr("accept")
    allowedFileType shouldBe ".csv"
  }

  private def shouldNotDisplayTheErrorMessageForNoEntries(implicit view: Document) = {
    val elements = view.getElementsByClass("govuk-warning-text")
    elements.size() shouldBe 0
  }

  private def shouldDisplayCorrectErrorMessageWithWarningText(errorMessage: String)(implicit view: Document) = {
    val elements = view.getElementsByClass("govuk-warning-text")
    elements.size() shouldBe 1
    elements.get(0).text() should include(errorMessage)
  }

  trait TestCase {
    implicit val request: FakeRequest[AnyContentAsEmpty.type] = FakeRequest()
    val homeView: bulk_email_removal_home = app.injector.instanceOf[bulk_email_removal_home]
  }
}
