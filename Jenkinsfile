pipeline {
    agent any

    tools {
        jdk 'JDK-21'
        maven 'Maven-3.9'
    }

    parameters {
        choice(name: 'DEPLOY_ENV', choices: ['dev', 'staging', 'prod'], description: 'Target S3 deployment environment')
        string(name: 'S3_BUCKET', defaultValue: 'la-charreada-artifacts-bucket', description: 'Destination AWS S3 bucket name')
        string(name: 'AWS_REGION', defaultValue: 'us-east-1', description: 'AWS region for S3 bucket')
        booleanParam(name: 'BUILD_DOCKER_IMAGE', defaultValue: false, description: 'Also build container image locally')
    }

    environment {
        APP_NAME        = 'la-charreada-webapp'
        ARTIFACT_JAR    = 'target/la-charreada-webapp-1.0.0.jar'
        AWS_CREDENTIALS = 'aws-s3-credentials'
    }

    options {
        buildDiscarder(logRotator(numToKeepStr: '15'))
        timestamps()
        timeout(time: 20, unit: 'MINUTES')
        disableConcurrentBuilds()
    }

    stages {
        stage('Checkout & Build Metadata') {
            steps {
                checkout scm
                script {
                    env.GIT_SHORT_SHA = sh(script: 'git rev-parse --short HEAD', returnStdout: true).trim()
                    env.BUILD_TAG_ID  = "${env.BUILD_NUMBER}-${env.GIT_SHORT_SHA}"
                }
                echo "Building ${APP_NAME} | Tag: ${env.BUILD_TAG_ID} | Env: ${params.DEPLOY_ENV}"
            }
        }

        stage('Verify JDK 21 & Maven Tools') {
            steps {
                sh '''
                    java -version
                    mvn -version
                    aws --version
                '''
            }
        }

        stage('Compile & Unit Tests') {
            steps {
                sh 'mvn -B clean test'
            }
            post {
                always {
                    junit allowEmptyResults: false, testResults: 'target/surefire-reports/*.xml'
                }
            }
        }

        stage('Package Executable JAR') {
            steps {
                sh 'mvn -B package -DskipTests'
                sh '''
                    sha256sum ${ARTIFACT_JAR} > target/artifact.sha256
                    cat target/artifact.sha256
                '''
                archiveArtifacts artifacts: 'target/*.jar, target/artifact.sha256', fingerprint: true
            }
        }

        stage('Generate Build Manifest') {
            steps {
                sh '''
                    cat << MANIFEST > target/build-manifest.json
                    {
                      "application": "${APP_NAME}",
                      "version": "1.0.0",
                      "buildNumber": "${BUILD_NUMBER}",
                      "gitCommit": "${GIT_SHORT_SHA}",
                      "environment": "${DEPLOY_ENV}",
                      "javaVersion": "21",
                      "artifact": "la-charreada-webapp-1.0.0.jar"
                    }
                    MANIFEST
                '''
            }
        }

        stage('Upload Artifact to AWS S3') {
            steps {
                withCredentials([[
                    $class: 'AmazonWebServicesCredentialsBinding',
                    credentialsId: env.AWS_CREDENTIALS,
                    accessKeyVariable: 'AWS_ACCESS_KEY_ID',
                    secretKeyVariable: 'AWS_SECRET_ACCESS_KEY'
                ]]) {
                    sh '''
                        S3_BASE="s3://${S3_BUCKET}/${APP_NAME}/${DEPLOY_ENV}"
                        echo "Uploading versioned artifact to ${S3_BASE}/${BUILD_TAG_ID}/"

                        aws s3 cp "${ARTIFACT_JAR}" "${S3_BASE}/${BUILD_TAG_ID}/${APP_NAME}-${BUILD_TAG_ID}.jar" \
                            --region "${AWS_REGION}" --sse AES256

                        aws s3 cp "target/artifact.sha256" "${S3_BASE}/${BUILD_TAG_ID}/artifact.sha256" \
                            --region "${AWS_REGION}" --sse AES256

                        aws s3 cp "target/build-manifest.json" "${S3_BASE}/${BUILD_TAG_ID}/build-manifest.json" \
                            --region "${AWS_REGION}" --sse AES256

                        # Update latest pointer
                        aws s3 cp "${ARTIFACT_JAR}" "${S3_BASE}/latest/${APP_NAME}-latest.jar" \
                            --region "${AWS_REGION}" --sse AES256
                    '''
                }
            }
        }

        stage('Build Docker Container') {
            when {
                expression { return params.BUILD_DOCKER_IMAGE }
            }
            steps {
                sh "docker build -t ${APP_NAME}:${env.BUILD_TAG_ID} -t ${APP_NAME}:latest ."
            }
        }
    }

    post {
        success {
            echo "SUCCESS: ${APP_NAME} (${env.BUILD_TAG_ID}) built with Java 21 + Maven and uploaded to s3://${params.S3_BUCKET}"
        }
        failure {
            echo "FAILED: Pipeline failed at build #${env.BUILD_NUMBER}. Check JUnit reports and console logs."
        }
        always {
            cleanWs()
        }
    }
}
