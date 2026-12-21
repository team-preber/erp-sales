/*
 * 서비스 CI 파이프라인 (모든 서비스 레포 공통, SERVICE_NAME만 다름)
 * - 브랜치(main, dev), PR: 빌드 + 테스트
 * - dev 브랜치: 이미지 빌드 후 ECR 푸시 (태그는 커밋 SHA 앞 12자리)
 * - erp-common 의존성을 GitHub Packages에서 받기 위해 빌드 단계에 자격증명 주입
 * - ECR 주소(ECR_REGISTRY)는 Jenkins 전역 환경변수, 로그인은 인스턴스 역할과 credential helper
 * - dev 브랜치: 이미지 푸시 후 배포 EC2에 SSH로 접속해 deploy.sh로 이 서비스만 교체
 *   (헬스체크 통과까지 기다리고, 실패하면 이전 태그로 되돌린 뒤 빌드 실패)
 * - 배포 EC2 주소(APP_HOST)는 Jenkins 전역 환경변수, SSH 키는 erp-app-ssh 자격증명
 * - main 브랜치: 이미지 푸시 후 EKS(erp-prod)에 helm으로 이 서비스만 롤링 교체
 *   (새 파드가 준비될 때까지 기다리고, 실패하면 이전 릴리스로 되돌린 뒤 빌드 실패)
 * 체크아웃은 Organization Folder가 자동으로 하므로 별도 단계 불필요.
 */
pipeline {
    // 별도 에이전트 없이 Jenkins 서버(Built-In Node)의 실행기에서 빌드
    agent any

    options {
        // 테스트가 멈춰도 실행기를 무한정 점유하지 않도록 제한
        timeout(time: 30, unit: 'MINUTES')
        // jenkins_home 디스크 보호: 빌드 기록은 최근 20개만 보관
        buildDiscarder(logRotator(numToKeepStr: '20'))
        // 같은 브랜치/PR에 새 커밋이 오면 진행 중인 이전 빌드는 취소
        disableConcurrentBuilds(abortPrevious: true)
        // 콘솔 로그 각 줄에 시간 표시
        timestamps()
    }

    environment {
        // 레포마다 이 값만 다름 (ECR 레포 이름과 같음)
        SERVICE_NAME = 'erp-sales'
        // erp-infra k8s/values/<이 값>.yaml 로 EKS에 배포
        EKS_SERVICE = 'sales'
    }

    stages {
        stage('Build & Test') {
            steps {
                // GitHub Packages(erp-common) 의존성 다운로드용 자격증명
                // erp-common을 아직 쓰지 않는 레포에서도 미리 주입해 두어,
                // 의존성을 추가할 때 Jenkinsfile을 수정하지 않아도 되게 함
                withCredentials([usernamePassword(credentialsId: 'github-packages-read',
                                                    // 읽기 전용 토큰
                                                  usernameVariable: 'GPR_USER',
                                                  passwordVariable: 'GPR_TOKEN')]) {
                    // build = 컴파일 + 테스트 + bootJar
                    // --no-daemon: 빌드 후 Gradle 프로세스를 종료해 메모리를 반환
                    sh './gradlew clean build --no-daemon'
                }
            }
            post {
                always {
                    // 성공/실패와 관계없이 테스트 결과를 Jenkins 화면에 수집
                    junit allowEmptyResults: true, testResults: '**/build/test-results/test/*.xml'
                }
            }
        }

        stage('Docker Build & Push') {
            // dev(개발 서버), main(운영 EKS) 커밋만 이미지로 만듦 (PR 빌드와 다른 브랜치는 테스트까지만)
            when { anyOf { branch 'dev'; branch 'main' } }
            steps {
                script {
                    String tag = env.GIT_COMMIT.take(12)
                    String image = "${env.ECR_REGISTRY}/${env.SERVICE_NAME}:${tag}"
                    // 태그가 Immutable이라 같은 커밋을 다시 push하면 실패함
                    // 이미 올라간 커밋이면 건너뛰어 재실행해도 실패하지 않게 함
                    int exists = sh(script: "docker manifest inspect ${image} > /dev/null 2>&1", returnStatus: true)
                    if (exists == 0) {
                        echo "${image} 이미 존재하여 건너뜀"
                    } else {
                        // 컨텍스트는 레포 루트, .dockerignore가 build/libs의 jar만 남김
                        sh "docker build -t ${image} ."
                        sh "docker push ${image}"
                    }
                    // 배포할 때 복사하기 쉽도록 빌드 화면 설명에 태그 표시
                    currentBuild.description = tag
                }
            }
        }

        stage('Deploy') {
            // dev 브랜치만 배포 EC2에 반영 (PR 빌드와 다른 브랜치는 배포하지 않음)
            when { branch 'dev' }
            steps {
                // 배포 EC2에서 .env의 이 서비스 태그를 바꾸고 이 서비스 컨테이너만 교체
                // deploy.sh가 헬스체크 실패 시 이전 태그로 되돌리고 종료 코드 1을 주므로 이 단계도 실패함
                sshagent(credentials: ['erp-app-ssh']) {
                    sh "ssh -o StrictHostKeyChecking=accept-new ubuntu@${env.APP_HOST} '/opt/erp/erp-infra/deploy/deploy.sh ${env.SERVICE_NAME} ${env.GIT_COMMIT.take(12)}'"
                }
            }
        }

        stage('Deploy EKS') {
            // main 브랜치만 운영 EKS(erp-prod)에 반영
            when { branch 'main' }
            environment {
                // 이 빌드 전용 kubeconfig (작업 공간 옆 임시 폴더라 이미지 빌드 컨텍스트에 섞이지 않음)
                KUBECONFIG = "${env.WORKSPACE}@tmp/kube/config"
            }
            steps {
                // 배포 차트와 values는 erp-infra main에 있음
                dir("${env.WORKSPACE}@erp-infra") {
                    git url: 'https://github.com/team-preber/erp-infra.git', branch: 'main'
                }
                // Jenkins 인스턴스 역할(erp-jenkins-role)로 클러스터에 인증, erp 네임스페이스에만 배포 권한
                sh 'aws eks update-kubeconfig --name erp-prod --region ap-northeast-2'
                // helm upgrade --install, 새 파드가 준비되지 않으면 이전 릴리스로 되돌리고 실패
                sh "${env.WORKSPACE}@erp-infra/k8s/scripts/deploy.sh ${env.EKS_SERVICE} ${env.GIT_COMMIT.take(12)}"
            }
        }
    }
}
