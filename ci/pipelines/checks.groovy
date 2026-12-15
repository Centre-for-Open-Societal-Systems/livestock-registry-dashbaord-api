def call() {

pipeline {
    // Docker only, no cluster or VPN access: any build agent, like the registries' build stages.
    agent any
    options {
        timestamps()
        disableConcurrentBuilds()
        timeout(time: 20, unit: 'MINUTES')
    }
    stages {
        stage('Promotion path') {
            // develop -> staging -> main only (ci/check_promotion.sh); a pull request from elsewhere fails here.
            when { changeRequest() }
            steps {
                // A fork's branch may be called staging too: only this repository's branches count.
                withEnv(["PROMOTION_HEAD=${env.CHANGE_FORK ? 'fork' : env.CHANGE_BRANCH}"]) {
                    sh 'bash ci/check_promotion.sh pull-request "$CHANGE_TARGET" "$PROMOTION_HEAD"'
                }
            }
        }
        stage('Validate and build isolated dashboard API') {
            steps { sh 'bash ci/run-isolated.sh' }
        }
        stage('Production gate (main)') {
            // Prod (ATI) runs main's image, promoted by digest from the image UAT ran (livestock-registry operator action
            // dashboard-api-promote-main, then prod-deploy). main must therefore hold exactly code that staging ran.
            when { allOf { branch 'main'; not { changeRequest() } } }
            steps {
                sh 'bash ci/check_promotion.sh main'
                archiveArtifacts artifacts: 'reports/release.json', fingerprint: true
                script {
                    currentBuild.description = 'main ' + sh(returnStdout: true, script: 'git rev-parse --short=12 HEAD').trim() +
                        ': promote with livestock-registry operator action dashboard-api-promote-main'
                }
            }
        }
    }
    post {
        always {
            junit allowEmptyResults: false, testResults: 'reports/pytest.xml'
        }
    }
}

}
return this
