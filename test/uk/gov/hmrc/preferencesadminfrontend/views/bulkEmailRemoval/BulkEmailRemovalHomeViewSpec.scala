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
import uk.gov.hmrc.preferencesadminfrontend.views.html.bulkEmailRemoval.bulk_email_removal_home

class BulkEmailRemovalHomeViewSpec extends ViewSpecBase {

  "view" should {
    "display correct contents" in new TestCase {
      implicit val viewAsDoc: Document = Jsoup.parse(homeView.apply("test_user").body)

      shouldContainCorrectTitle()
      shouldContainCorrectHeading()
      shouldContainCorrectCsvLabel()
      shouldContainCorrectActionButton()
      shouldContainInputFileButtonWithFileTypeCsv()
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

  trait TestCase {
    implicit val request: FakeRequest[AnyContentAsEmpty.type] = FakeRequest()
    val homeView: bulk_email_removal_home = app.injector.instanceOf[bulk_email_removal_home]
  }
}
