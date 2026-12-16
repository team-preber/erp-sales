/*
 * 서비스 CI 파이프라인 (모든 서비스 레포 공통)
 * - 브랜치(main, dev), PR: 빌드 + 테스트
 * - erp-common 의존성을 GitHub Packages에서 받기 위해 빌드 단계에 자격증명 주입
 * - 이미지 빌드,ECR 푸시,배포 단계는 ERP-110에서 추가 예정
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
    }
}
