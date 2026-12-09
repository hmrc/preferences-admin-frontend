/*
 * Copyright 2024 HM Revenue & Customs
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

package uk.gov.hmrc.preferencesadminfrontend.model

sealed trait BulkOptOutResult {
  val nino: String
}
sealed trait HasFailedBulkOptOutResult extends BulkOptOutResult

case class InvalidNinoBulkOptOutResult(nino: String) extends HasFailedBulkOptOutResult
case class FailedCallBulkOptOutResult(nino: String) extends HasFailedBulkOptOutResult
case class ProcessedBulkOptOutResult(nino: String, optOutResult: OptOutResult) extends BulkOptOutResult

sealed trait BulkEmailOptOutResult {
  val email: String
}
sealed trait HasFailedBulkEmailOptOutResult extends BulkEmailOptOutResult

case class InvalidEmailBulkOptOutResult(email: String) extends HasFailedBulkEmailOptOutResult
case class FailedCallBulkEmailOptOutResult(email: String) extends HasFailedBulkEmailOptOutResult
case class ProcessedBulkEmailOptOutResult(email: String, optOutResult: OptOutResult) extends BulkEmailOptOutResult
