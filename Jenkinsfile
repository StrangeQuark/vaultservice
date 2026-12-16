pipeline {
    agent { label 'linux-agent' }

    environment {
        KUBERNETES_CICD_TOKEN = credentials('KUBERNETES_CICD_TOKEN')
    }

    stages {
        stage("Retrieve Env Vars") {
            steps {
                withCredentials([file(credentialsId: 'vault-env', variable: 'ENV_FILE')]) {
                    script {
                        sh "cp \"$ENV_FILE\" vaultservice.env"
                    }
                }
            }
        }

        stage("Test") {
            steps {
                sh "./mvnw clean test"
            }
        }

        stage("Deploy & Health Check") {
            steps {
                script {
                    def kubernetesEnabled = env.KUBERNETES_ENABLED == "true"

                    if(kubernetesEnabled) {
                        def imageRepository = env.SERVICE_IMAGE_REPOSITORY
                        def kubernetesServiceUrl = env.KUBERNETESERVICE_URL

                        if(imageRepository.isEmpty() || kubernetesServiceUrl.isEmpty())
                            error("VaultService Kubernetes deployment configuration is incomplete")

                        def image = imageRepository + ":" + env.BUILD_NUMBER

                        withEnv(["SERVICE_IMAGE=" + image, "KUBERNETESERVICE_URL=" + kubernetesServiceUrl]) {
                            sh "docker build -t " + image + " ."
                            sh "docker push " + image
                            sh '''
                                curl --fail-with-body -X POST \\
                                    -H "X-CICD-TOKEN: $KUBERNETES_CICD_TOKEN" \\
                                    -F "serviceName=vaultservice" \\
                                    -F "image=$SERVICE_IMAGE" \\
                                    -F "environmentFile=@vaultservice.env" \\
                                    "$KUBERNETESERVICE_URL/api/kubernetes/deploy"
                            '''
                        }
                        return
                    }

                    try {
                        sh "docker compose --env-file vaultservice.env up --build -d --wait --wait-timeout 600"
                        echo "Compose startup checks passed."
                    } catch (ex) {
                        echo "Unexpected failure: ${ex.getMessage()}"
                        sh(returnStatus: true, script: "docker compose --env-file vaultservice.env down")
                        throw ex
                    }
                }
            }
        }
    }
    post {
        always {
            sh "rm -f vaultservice.env"
            echo "Cleaned up vaultservice.env"
        }
    }
}
