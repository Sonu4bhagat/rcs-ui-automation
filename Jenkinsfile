// Set once the test run finishes. The test run itself sends the detailed report email; if the build
// stops before that (checkout/compile error, timeout, abort), post{} sends a short notification instead.
def testsCompleted = false

// Description of what this build runs, e.g. "Enterprise + Reseller" (shown in build history and emails)
def testScope = ''

// All TestNG suite files live in this folder (the generated selected-suites.xml is written there too)
def SUITES_DIR = 'src/test/resources/suites'

// Tick-box parameter -> TestNG suite file in SUITES_DIR (one folder per user role under src/test/java/tests)
// inAll: false keeps a group out of ALL_TESTS (it runs only when its own box is ticked).
// RCS is out of ALL_TESTS until the staging Enterprise login has an Active RCS service account - set it to true then.
def TEST_GROUPS = [
    [param: 'COMMON',      name: 'Common',      file: 'common.xml',     inAll: true],
    [param: 'ENTERPRISE',  name: 'Enterprise',  file: 'enterprise.xml', inAll: true],
    [param: 'RESELLER',    name: 'Reseller',    file: 'reseller.xml',   inAll: true],
    [param: 'SUPER_ADMIN', name: 'Super Admin', file: 'superadmin.xml', inAll: true],
    [param: 'CCS',         name: 'CCS',         file: 'ccs.xml',        inAll: true],
    [param: 'RCS',         name: 'RCS',         file: 'rcs.xml',        inAll: false]
]

pipeline {
    agent any

    options {
        // Chrome/chromedriver processes are force-killed at start, so builds must not overlap
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '30', artifactNumToKeepStr: '15'))
    }

    parameters {
        // Tick one or more groups - all ticked groups run together in this one build (one report, one email)
        booleanParam(name: 'ALL_TESTS',   defaultValue: false, description: 'Run ALL test cases (every portal). Overrides the boxes below.')
        booleanParam(name: 'COMMON',      defaultValue: false, description: 'Common tests - covering all roles, e.g. login (tests/common)')
        booleanParam(name: 'ENTERPRISE',  defaultValue: false, description: 'Enterprise portal tests (tests/enterprise)')
        booleanParam(name: 'RESELLER',    defaultValue: false, description: 'Reseller portal tests (tests/reseller)')
        booleanParam(name: 'SUPER_ADMIN', defaultValue: false, description: 'Super Admin portal tests (tests/superadmin)')
        booleanParam(name: 'CCS',         defaultValue: false, description: 'CCS project tests - CCS Enterprise login, SSO to CCS-Live, Users management, Call Flow / Queue (tests/ccs)')
        booleanParam(name: 'RCS',         defaultValue: false, description: 'RCS project tests - Enterprise login, SSO to the RCS portal, Assistant flow, Assistant list, Media Library (tests/rcs). Uses the Enterprise account, so it runs after the Enterprise suite. Not part of ALL_TESTS yet.')
        string(name: 'TEST_CLASS', defaultValue: '',
               description: 'Optional - run only specific class(es) instead of the boxes above. e.g. LoginTest  |  LoginTest,SuperAdminDashboardTest  |  LoginTest#testSuperAdminLogin. Leave empty to use the boxes. If nothing is ticked and this is empty, ALL tests run.')
        booleanParam(name: 'HEADLESS', defaultValue: true, description: 'Run browser in headless mode')
        choice(name: 'RETRY_COUNT', choices: ['2', '1', '3', '0'], description: 'Times a failed test is run again before it is reported as failed (0 = no retry). Each retry starts from the page the test started on.')
        booleanParam(name: 'SEND_EMAIL', defaultValue: true, description: 'Send the execution summary email with the Extent report attached')
        choice(name: 'REPORT_TYPE', choices: ['Execution', 'Release', 'Custom', 'None'],
               description: 'Excel report attached to the email. Execution: reports 1, 3, 4. Release: all 8 reports. Custom: only the reports ticked below. None: no Excel report (the email and Extent report are sent as usual).')
        // Used only when REPORT_TYPE = Custom
        booleanParam(name: 'REPORT_1_EXECUTION_SUMMARY',     defaultValue: true,  description: 'Custom only - 1. Release Execution Summary (every execution)')
        booleanParam(name: 'REPORT_2_TRACEABILITY_MATRIX',   defaultValue: false, description: 'Custom only - 2. Requirement Traceability Matrix (needs src/test/resources/reports/requirement_mapping.csv)')
        booleanParam(name: 'REPORT_3_TEST_CASE_DETAILS',     defaultValue: true,  description: 'Custom only - 3. Test Case Execution Details (every execution)')
        booleanParam(name: 'REPORT_4_FAILED_TEST_ANALYSIS',  defaultValue: true,  description: 'Custom only - 4. Failed Test Case Analysis (every execution)')
        booleanParam(name: 'REPORT_5_DEFECT_SUMMARY',        defaultValue: false, description: 'Custom only - 5. Defect Summary (needs src/test/resources/reports/defects.csv)')
        booleanParam(name: 'REPORT_6_AUTOMATION_COVERAGE',   defaultValue: false, description: 'Custom only - 6. Automation Coverage (manual counts in src/test/resources/reports/manual_test_counts.csv)')
        booleanParam(name: 'REPORT_7_AUTOMATION_STABILITY',  defaultValue: false, description: 'Custom only - 7. Automation Stability (uses the run history of earlier builds)')
        booleanParam(name: 'REPORT_8_RELEASE_SIGNOFF',       defaultValue: false, description: 'Custom only - 8. Release Sign-off (draft, before release closure)')
        string(name: 'RELEASE_VERSION', defaultValue: '',
               description: 'Optional - release version shown in the Excel report and the email subject, e.g. 1.4.0 (letters, digits, . _ - only)')
        string(name: 'EMAIL_RECIPIENTS', defaultValue: 'sonu.bhagat@altiquence.com,aryan.sonu7562@gmail.com,vikas.laddipeerla@altiquence.com,vikas.goud258@gmail.com,rahul.yadav@altiquence.com', description: 'Comma-separated list of report recipients')
    }

    environment {
        MAVEN_OPTS = "-Xmx2048m"
    }

    stages {
        stage('Checkout Code') {
            steps {
                echo 'Checking out source code...'
                git branch: 'main', url: 'https://github.com/Sonu4bhagat/rcs-ui-automation.git'
            }
        }

        stage('Initialize Environment') {
            steps {
                echo 'Cleaning up leftover processes...'
                bat 'TASKKILL /F /IM chromedriver.exe /T /FI "status eq running" 2>NUL || echo No running chromedriver processes found.'
                bat 'TASKKILL /F /IM chrome.exe /T /FI "status eq running" 2>NUL || echo No running chrome processes found.'
                echo 'Checking Java and Maven versions...'
                bat 'java -version'
                bat 'mvn -version'
            }
        }

        stage('Compile Project') {
            steps {
                echo 'Cleaning and Compiling project...'
                bat 'mvn -B clean compile -DskipTests'
            }
        }

        stage('Execute Automation Suite') {
            steps {
                timeout(time: 180, unit: 'MINUTES') {
                    script {
                        // Spaces removed and value quoted: cmd.exe treats unquoted commas as argument separators
                        def recipients = params.EMAIL_RECIPIENTS.replaceAll('\\s', '')
                        // maven.test.failure.ignore lets the run finish so the email/report is always produced;
                        // the junit step below then marks the build UNSTABLE when any test fails.
                        def commonArgs = "-B -Dbrowser.headless=${params.HEADLESS} -Dmaven.test.failure.ignore=true " +
                                "\"-Demail.enable=${params.SEND_EMAIL}\" \"-Demail.recipients=${recipients}\"" +
                                " -Dretry.max.attempts=${params.RETRY_COUNT ?: '2'}"

                        // Excel report settings (read by utils.ReleaseReportWorkbook). The version is passed to cmd.exe,
                        // so only safe characters are allowed.
                        def releaseVersion = (params.RELEASE_VERSION ?: '').trim()
                        if (releaseVersion && !(releaseVersion ==~ /[A-Za-z0-9._-]+/)) {
                            error "RELEASE_VERSION is invalid: '${releaseVersion}'. Use letters, digits, '.', '_' or '-', e.g. 1.4.0"
                        }
                        def reportType = params.REPORT_TYPE ?: 'Execution'
                        commonArgs += " \"-Dreport.type=${reportType}\""
                        if (reportType == 'Custom') {
                            def reportParams = ['REPORT_1_EXECUTION_SUMMARY', 'REPORT_2_TRACEABILITY_MATRIX',
                                                'REPORT_3_TEST_CASE_DETAILS', 'REPORT_4_FAILED_TEST_ANALYSIS',
                                                'REPORT_5_DEFECT_SUMMARY', 'REPORT_6_AUTOMATION_COVERAGE',
                                                'REPORT_7_AUTOMATION_STABILITY', 'REPORT_8_RELEASE_SIGNOFF']
                            def sheets = []
                            for (int i = 0; i < reportParams.size(); i++) {
                                if (params[reportParams[i]]) {
                                    sheets << (i + 1)
                                }
                            }
                            if (sheets.isEmpty()) {
                                echo 'REPORT_TYPE is Custom but no report is ticked - no Excel report for this build.'
                            }
                            commonArgs += " \"-Dreport.sheets=${sheets.join(',')}\""
                            echo "Excel report: Custom - reports ${sheets.join(', ')}"
                        } else {
                            echo "Excel report: ${reportType}"
                        }
                        if (releaseVersion) {
                            commonArgs += " \"-Drelease.version=${releaseVersion}\""
                        }

                        def testClass = (params.TEST_CLASS ?: '').trim()
                        def mvnTarget

                        if (testClass) {
                            // Only class/method names - the value is passed to cmd.exe
                            if (!(testClass ==~ /[A-Za-z0-9_.#,*+]+/)) {
                                error "TEST_CLASS is invalid: '${testClass}'. Example: LoginTest or LoginTest,SuperAdminDashboardTest"
                            }
                            testScope = "Test class(es): ${testClass}"
                            mvnTarget = "-Dtest=${testClass}"
                        } else {
                            def selected = []
                            for (group in TEST_GROUPS) {
                                if (params[group.param]) {
                                    selected << group
                                }
                            }

                            def allTests = params.ALL_TESTS || selected.isEmpty()
                            if (allTests) {
                                // Same group files as ticking every box, so "all" runs the roles in parallel too
                                // (groups with inAll: false are left out unless their own box is ticked)
                                def all = []
                                for (group in TEST_GROUPS) {
                                    if (group.inAll || params[group.param]) {
                                        all << group
                                    }
                                }
                                selected = all
                            }

                            if (selected.size() == 1) {
                                testScope = selected[0].name
                                mvnTarget = "-DsuiteXmlFile=${SUITES_DIR}/${selected[0].file}"
                            } else {
                                // Several groups: one parent suite over the groups' suite files, so the build
                                // produces a single report and a single email. utils.RoleSuitesInParallel runs
                                // the role suites (one account each) at the same time, then RCS (shares the
                                // Enterprise account), then Common on its own.
                                def names = []
                                def suiteFiles = ''
                                for (group in selected) {
                                    names << group.name
                                    suiteFiles += "        <suite-file path=\"${group.file}\"/>\n"
                                }
                                testScope = allTests ? 'All Tests' : names.join(' + ')
                                // Written next to the group suite files, so their paths stay relative to it
                                writeFile file: "${SUITES_DIR}/selected-suites.xml", text: """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE suite SYSTEM "https://testng.org/testng-1.0.dtd">
<!-- Generated by the Jenkins build for: ${testScope} -->
<suite name="Selected: ${testScope}">
    <listeners>
        <listener class-name="utils.RoleSuitesInParallel"/>
    </listeners>
    <suite-files>
${suiteFiles}    </suite-files>
</suite>
"""
                                mvnTarget = "-DsuiteXmlFile=${SUITES_DIR}/selected-suites.xml"
                            }
                        }

                        currentBuild.description = testScope
                        echo "Running: ${testScope} (Headless: ${params.HEADLESS})"
                        // TEST_SCOPE is read by the report email ("Test Scope" line)
                        // Credentials come only from the Jenkins Credentials store (Manage Jenkins > Credentials).
                        // They are exposed to Maven as environment variables named after the config key
                        // (superadmin.password -> SUPERADMIN_PASSWORD, read by utils.ConfigReader), never as
                        // -D arguments, so they do not appear on the command line, and Jenkins masks them in the log.
                        // Required: the build stops if any of these is missing (all logins depend on them)
                        def credentialBindings = [
                            usernamePassword(credentialsId: 'superadmin',     usernameVariable: 'SUPERADMIN_EMAIL',        passwordVariable: 'SUPERADMIN_PASSWORD'),
                            usernamePassword(credentialsId: 'enterprise',     usernameVariable: 'ENTERPRISE_EMAIL',        passwordVariable: 'ENTERPRISE_PASSWORD'),
                            usernamePassword(credentialsId: 'reseller',       usernameVariable: 'RESELLER_EMAIL',          passwordVariable: 'RESELLER_PASSWORD'),
                            usernamePassword(credentialsId: 'CCS_enterprise', usernameVariable: 'CCS_ENTERPRISE_USERNAME', passwordVariable: 'CCS_ENTERPRISE_PASSWORD'),
                            usernamePassword(credentialsId: 'email_sender',   usernameVariable: 'EMAIL_SENDER',            passwordVariable: 'EMAIL_PASSWORD')
                        ]
                        // Optional (Secret text): used only by some tests, so a missing one is reported, not fatal
                        def optionalSecrets = [
                            [id: 'ccs.users.email',    variable: 'CCS_USERS_EMAIL',    usedBy: 'CCS Add-User tests'],
                            [id: 'ccs.users.contact',  variable: 'CCS_USERS_CONTACT',  usedBy: 'CCS contact-number test'],
                            [id: 'login.fallback.otp', variable: 'LOGIN_FALLBACK_OTP', usedBy: 'login when the OTP email cannot be read']
                        ]
                        for (secret in optionalSecrets) {
                            try {
                                withCredentials([string(credentialsId: secret.id, variable: secret.variable)]) { }
                                credentialBindings << string(credentialsId: secret.id, variable: secret.variable)
                            } catch (err) {
                                echo "WARNING: optional credential '${secret.id}' not found in Jenkins - ${secret.usedBy} may fail. Add it as 'Secret text' under Manage Jenkins > Credentials > System > Global."
                            }
                        }

                        withEnv(["TEST_SCOPE=${testScope}"]) {
                            withCredentials(credentialBindings) {
                                bat "mvn test ${mvnTarget} ${commonArgs}"
                            }
                        }
                        testsCompleted = true
                    }
                }
            }
        }
    }

    post {
        always {
            // Archive test artifacts first to ensure they are available for viewing
            archiveArtifacts artifacts: 'test-output/**/*', allowEmptyArchive: true
            archiveArtifacts artifacts: 'target/surefire-reports/**/*', allowEmptyArchive: true

            // Parse JUnit results for Jenkins trend charts (TEST-*.xml only; testng-results.xml is not JUnit format)
            junit testResults: 'target/surefire-reports/TEST-*.xml', allowEmptyResults: true

            script {
                if (params.SEND_EMAIL && !testsCompleted) {
                    // Uses Jenkins' own mail settings (Manage Jenkins > System > E-mail Notification).
                    try {
                        mail to: params.EMAIL_RECIPIENTS,
                             charset: 'UTF-8',
                             subject: "[BUILD ERROR] Jenkins: ${env.JOB_NAME} #${env.BUILD_NUMBER} - automated tests did not complete",
                             body: """RCS Automation - Build Error

The automated test run did not complete, so no test report was produced for this build.
This usually means the build failed before or during the test run (code checkout, compilation,
timeout or a manual abort) - it is not a test result.

Job Name     : ${env.JOB_NAME}
Build Number : #${env.BUILD_NUMBER}
Build Status : ${currentBuild.currentResult}
Test Scope   : ${testScope ?: 'not determined - the build stopped before the test stage'}
Duration     : ${currentBuild.durationString.replace(' and counting', '')}

Console Output (cause of the error):
${env.BUILD_URL}console

This is an automated email from Jenkins"""
                    } catch (err) {
                        echo "Build-error email not sent (configure Manage Jenkins > System > E-mail Notification): ${err.message}"
                    }
                }
            }
        }
    }
}
