
# preferences-admin-frontend

[![Build Status](https://travis-ci.org/hmrc/preferences-admin-frontend.svg)](https://travis-ci.org/hmrc/preferences-admin-frontend) [ ![Download](https://api.bintray.com/packages/hmrc/releases/preferences-admin-frontend/images/download.svg) ](https://bintray.com/hmrc/releases/preferences-admin-frontend/_latestVersion)

## How to add a new user?

You need to provide a username and a password. 
The username is a string i.e. "firstName.lastName".
The password is a Base64 encoded an encrypted password. In order to generate a password you can refer to the ticket SUP-8526.

The configuration must be updated with the new user and the application should be redeployed.

# API

| Path                                            | Supported Methods | Description                                                                                                              |
|-------------------------------------------------|-------------------|--------------------------------------------------------------------------------------------------------------------------|
| `/bulk-email-removal`                              | GET               | Display the file upload page for bulk fraud email opt outs    [More...](#get-bulk-email-removal)|

### GET /bulk-email-removal

Authenticated by stride auth. Displays the csv file upload page to process the bulk fraud emails.

### License

This code is open source software licensed under the [Apache 2.0 License]("http://www.apache.org/licenses/LICENSE-2.0.html")