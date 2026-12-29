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

package uk.gov.hmrc.preferencesadminfrontend.auth

import org.scalatestplus.play.PlaySpec
import play.api.libs.json.{ JsResultException, Json }

class OperatorDetailsSpec extends PlaySpec {

  "Json Reads" should {
    "read the valid json" in new TestCase {
      Json.parse(operatorDetailsJsonString).as[OperatorDetails] mustBe operatorDetailsOb
    }

    "throw exception for invalid json" in new TestCase {
      intercept[JsResultException] {
        Json.parse(operatorDetailsInvalidJsonString).as[OperatorDetails]
      }
    }
  }

  "Json Writes" should {
    "write the object correctly" in new TestCase {
      Json.toJson(operatorDetailsOb) mustBe Json.parse(operatorDetailsJsonString)
    }
  }

  trait TestCase {
    val pid = "12345"
    val email = "test@test.com"

    val operatorDetailsOb = OperatorDetails(roles = List("dc"), pid = Some(pid), email = email)

    val operatorDetailsJsonString: String = """{"roles":["dc"],"pid":"12345","email":"test@test.com"}""".stripMargin

    val operatorDetailsInvalidJsonString: String = """{}""".stripMargin
  }
}
