pipeline {
    agent none

    options {
        skipDefaultCheckout()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    environment {
        APP_DIR     = 'D:\\PMS_Mobile_App'
        CONFIG_DIR  = 'D:\\PMS_Mobile_App\\config'
        CONFIG_URI  = 'file:D:/PMS_Mobile_App/config/'
        JAR_PATH    = 'D:\\PMS_Mobile_App\\SCM.jar'
        BACKUP_PATH = 'D:\\PMS_Mobile_App\\SCM.jar.bak'
        LOG_OUT     = 'D:\\PMS_Mobile_App\\scm.log'
        LOG_ERR     = 'D:\\PMS_Mobile_App\\scm.err.log'
        APP_PORT    = '8081'
    }

    stages {
        stage('Build JAR on EC2') {
            agent { label 'built-in' }
            steps {
                checkout scm
                sh 'mvn -v'
                sh 'mvn clean package -DskipTests'
                stash name: 'scm-jar', includes: 'target/SCM.jar'
            }
        }

        stage('Deploy to Windows Server (45.118.160.203)') {
            agent { label 'win-45-pms' }
            steps {
                unstash 'scm-jar'
                bat '''
                    @echo off
                    if not exist "%CONFIG_DIR%\\application-live.properties" (
                        echo ERROR: Missing %CONFIG_DIR%\\application-live.properties on server!
                        exit /b 1
                    )
                    if not exist "target\\SCM.jar" (
                        echo ERROR: target\\SCM.jar not found after unstash!
                        exit /b 1
                    )

                    echo Stopping existing process on port %APP_PORT%...
                    powershell -NoProfile -Command "$pids = Get-NetTCPConnection -LocalPort %APP_PORT% -State Listen -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique; if ($pids) { foreach ($id in $pids) { Write-Host 'Stopping PID' $id; Stop-Process -Id $id -Force -ErrorAction SilentlyContinue }; Start-Sleep -Seconds 3 } else { Write-Host 'Nothing listening on port %APP_PORT%' }"

                    if exist "%JAR_PATH%" (
                        echo Backing up existing JAR...
                        copy /Y "%JAR_PATH%" "%BACKUP_PATH%" >nul
                    )

                    echo Copying new SCM.jar...
                    copy /Y "target\\SCM.jar" "%JAR_PATH%" >nul
                    if errorlevel 1 (
                        echo ERROR: Failed to copy new SCM.jar
                        exit /b 1
                    )

                    echo Starting SCM.jar detached...
                    set JENKINS_NODE_COOKIE=dontKillMe
                    set BUILD_ID=dontKillMe
                    powershell -NoProfile -Command "Start-Process -FilePath 'java' -ArgumentList '-jar','%JAR_PATH%','--spring.profiles.active=live','--spring.config.additional-location=%CONFIG_URI%','--pms.notifications.push.enabled=true' -WorkingDirectory '%APP_DIR%' -RedirectStandardOutput '%LOG_OUT%' -RedirectStandardError '%LOG_ERR%' -WindowStyle Hidden"

                    echo Waiting for port %APP_PORT% to start listening...
                    powershell -NoProfile -Command "$ok = $false; for ($i = 0; $i -lt 30; $i++) { Start-Sleep -Seconds 2; $conn = Get-NetTCPConnection -LocalPort %APP_PORT% -State Listen -ErrorAction SilentlyContinue; if ($conn) { Write-Host 'Application is listening on port %APP_PORT%'; $ok = $true; break } }; if (-not $ok) { Write-Host 'ERROR: Application did not start listening on port %APP_PORT% within 60s'; if (Test-Path '%LOG_OUT%') { Write-Host '--- Last 40 lines of scm.log ---'; Get-Content '%LOG_OUT%' -Tail 40 }; if (Test-Path '%LOG_ERR%') { Write-Host '--- Last 40 lines of scm.err.log ---'; Get-Content '%LOG_ERR%' -Tail 40 }; exit 1 }"
                '''
            }
        }
    }

    post {
        success {
            echo 'PMS Backend deployed successfully to http://45.118.160.203:8081'
        }
        failure {
            echo 'Deployment failed - check console log and D:\\PMS_Mobile_App\\scm.log / scm.err.log'
        }
    }
}
