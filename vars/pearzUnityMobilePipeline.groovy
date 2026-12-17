def call(Map config = [:]) {
    def mobilePlatform = config.get('mobilePlatform', 'Android')
        .toString().trim()
    boolean isIos = mobilePlatform.equalsIgnoreCase('iOS')
    boolean isWebGL = mobilePlatform.equalsIgnoreCase('WebGL')
    boolean isAndroid = !isIos && !isWebGL
    // Cấu hình WebGL nằm ở pearzWebGL để giữ hàm này dưới giới hạn
    // kích thước method của Jenkins CPS.
    def web = isWebGL ? pearzWebGL.readConfig(config) : [:]
    def iosBuildToDevice = config.get(
        'iosBuildToDevice', params.IOS_BUILD_TO_DEVICE ?: false
    ).toString().trim().toBoolean()
    // Mặc định tắt: một job iOS đang chạy sẽ không tự nhiên bắt đầu đẩy build
    // lên App Store Connect chỉ vì nâng phiên bản thư viện.
    def uploadToTestFlight = config.get(
        'uploadToTestFlight', params.UPLOAD_TO_TESTFLIGHT ?: false
    ).toString().trim().toBoolean()
    def appStoreConnectApiKeyCredentialsId = config.get(
        'appStoreConnectApiKeyCredentialsId',
        'appstore-connect-api-key'
    ).toString().trim()
    // Key ID và Issuer ID là định danh, không phải bí mật, nên nhận thẳng từ
    // config/tham số job thay vì bắt tạo thêm hai credential.
    def appStoreConnectKeyId = config.get(
        'appStoreConnectKeyId', params.APP_STORE_CONNECT_KEY_ID ?: ''
    ).toString().trim()
    def appStoreConnectIssuerId = config.get(
        'appStoreConnectIssuerId', params.APP_STORE_CONNECT_ISSUER_ID ?: ''
    ).toString().trim()
    // Mặc định tắt: chỉ cài APK lên máy Android cắm vào agent khi job bật rõ.
    def androidInstallToDevice = config.get(
        'androidInstallToDevice', params.ANDROID_INSTALL_TO_DEVICE ?: false
    ).toString().trim().toBoolean()
    // Để trống thì cài lên mọi máy đang ở trạng thái "device" trong
    // `adb devices`; điền serial (cách nhau bằng dấu cách/phẩy) để chọn máy.
    def androidDeviceSerial = config.get(
        'androidDeviceSerial', params.ANDROID_DEVICE_SERIAL ?: ''
    ).toString().trim()
    def configuredAdbExe = config.get('adbExe', '').toString().trim()
    // iOS bắt buộc chạy trên macOS; Android giữ nguyên "any" như trước để
    // không đổi cách chọn node của các job Android đang chạy. Nhãn rỗng
    // tương đương `agent any`.
    def macAgentLabel = config.get('macAgentLabel', 'macos').toString().trim()
    if (isIos && !macAgentLabel) {
        throw new IllegalArgumentException(
            'macAgentLabel must not be empty for iOS builds.'
        )
    }
    def agentLabelExpression = isIos ? macAgentLabel : ''
    // Keep each job's checkout and Unity cache in its own persistent folder.
    def workspaceRoot = config.get(
        'workspaceRoot', '/Users/pearzgamesfuntap.vn/JenkinsBuilds'
    ).toString().trim()
    def pearzCiVersion = readPearzCiVersion()
    def repositoryUrl = config.get(
        'repositoryUrl',
        params.PROJECT_REPOSITORY_URL ?: ''
    ).toString().trim()
    def repositoryCredentialsId = config.get(
        'repositoryCredentialsId',
        'github-ssh'
    ).toString().trim()
    // Một repository có thể chứa project Unity trong thư mục con. Mặc định
    // vẫn là workspace để các job hiện có không đổi hành vi.
    def unityProjectPath = config.get(
        'unityProjectPath',
        params.UNITY_PROJECT_PATH ?: ''
    ).toString().trim()
    if (unityProjectPath) {
        if (
            unityProjectPath.startsWith('/') ||
            unityProjectPath ==~ /^[A-Za-z]:.*/
        ) {
            throw new IllegalArgumentException(
                'unityProjectPath must be a relative path inside the repository.'
            )
        }
        unityProjectPath = unityProjectPath.replace('\\', '/')
            .replaceAll('^/+|/+$', '')
        if (
            !unityProjectPath ||
            unityProjectPath.tokenize('/').contains('..')
        ) {
            throw new IllegalArgumentException(
                'unityProjectPath must be a relative path inside the repository.'
            )
        }
    }
    def telegramCredentialsId = config.get(
        'telegramCredentialsId',
        ''
    ).toString().trim()
    def defaultGitBranch = config.get('gitBranch', 'master')
    // Git plugin mặc định cho clone/fetch, checkout và submodule mỗi bước
    // 10 phút; repository lớn (nhiều asset, LFS, submodule) clone lần đầu
    // vượt mức đó. Một giá trị dùng chung cho cả ba bước.
    def gitTimeoutMinutes = config.get('gitTimeoutMinutes', 60).toString().trim()
    if (!(gitTimeoutMinutes ==~ /[1-9][0-9]*/)) {
        throw new IllegalArgumentException(
            'gitTimeoutMinutes must be a positive whole number of minutes.'
        )
    }
    gitTimeoutMinutes = gitTimeoutMinutes.toInteger()
    def configuredRcloneExe = config.get(
        'rcloneExe',
        ''
    ).toString().trim()
    def configuredUnityHubRoot = config.get(
        'unityHubRoot',
        ''
    ).toString().trim()
    def macRcloneExe = config.get(
        'macRcloneExe',
        configuredRcloneExe ?: 'rclone'
    )
    // telegramApiUrl: để trống là Bot API chính thức (file tối đa 50 MB).
    // Đặt 'http://127.0.0.1:8081' khi chạy telegram-bot-api --local trên
    // agent để gửi được file build đến 2 GB.
    def telegramApiUrl = config.get('telegramApiUrl', '').toString().trim()
    def telegramSendFile = config.get('telegramSendFile', false).toString().toBoolean()
    def driveRemote = config.get('driveRemote', 'gdrive')
    def driveRoot = config.get('driveRoot', 'JenkinsBuild')
    def buildsToKeep = config.get('buildsToKeep', 30).toString()
    def artifactBuildsToKeep = config.get('artifactBuildsToKeep', 10).toString()
    def telegramMaxCommits = config.get('telegramMaxCommits', 10).toString().toInteger()
    if (telegramMaxCommits < 1) {
        throw new IllegalArgumentException('telegramMaxCommits must be at least 1.')
    }
    def macUnityHubRoot = config.get(
        'macUnityHubRoot',
        configuredUnityHubRoot ?: '/Applications/Unity/Hub/Editor'
    )
    // Bộ lọc webhook bám giá trị MẶC ĐỊNH của job, không bám giá trị của
    // lần chạy này. Dùng params.GIT_BRANCH ở đây sẽ khiến một lần
    // "Build with Parameters" nhập branch khác âm thầm đổi luôn branch mà
    // webhook lắng nghe, và job bắt đầu phản ứng với sai branch cho tới
    // lần build webhook kế tiếp. Việc checkout vẫn dùng giá trị lần chạy,
    // nên build tay một branch khác vẫn hoạt động như cũ.
    def webhookBranch = normalizeGitBranch(
        readConfiguredBranchDefault() ?:
        (params.GIT_BRANCH?.toString()?.trim() ?: defaultGitBranch)
    )
    def webhookRepository = extractGitHubRepository(repositoryUrl)
    def webhookRepositoryJsonPath = config.get(
        'webhookRepositoryJsonPath',
        '$.repository.full_name'
    ).toString().trim()
    def webhookProviderName = config.get(
        'webhookProviderName',
        'GitHub'
    ).toString().trim()
    if (!webhookRepositoryJsonPath) {
        throw new IllegalArgumentException(
            'webhookRepositoryJsonPath must not be empty.'
        )
    }
    if (!webhookProviderName) {
        throw new IllegalArgumentException(
            'webhookProviderName must not be empty.'
        )
    }
    def webhookFilterExpression = webhookRepository
        ? '^' + regexEscape(webhookRepository) +
            ' refs/heads/' + regexEscape(webhookBranch) + '$'
        : '^refs/heads/' + regexEscape(webhookBranch) + '$'

    // Build webhook bị bỏ ngay khi bắt đầu nếu đã có push mới hơn đang chờ
    // trong hàng đợi của job; build bấm tay luôn được chạy tới cùng.
    if (isSupersededWebhookBuild()) {
        currentBuild.result = 'NOT_BUILT'
        currentBuild.description = 'Skipped: a newer push is queued'
        echo 'A newer webhook build is queued; this build is skipped.'
        return
    }

    pipeline {
        agent {
            node {
                label "${agentLabelExpression}"
                customWorkspace "${workspaceRoot}/${env.JOB_NAME}"
            }
        }

        options {
            timestamps()
            // Không huỷ build đang chạy: build tay (ví dụ AAB phát hành)
            // luôn chạy xong. Build webhook cũ tự bỏ qua khi có push mới
            // hơn đang chờ (xem isSupersededWebhookBuild).
            disableConcurrentBuilds()
            quietPeriod(5)
            skipDefaultCheckout(true)
            buildDiscarder(
                logRotator(
                    numToKeepStr: buildsToKeep,
                    artifactNumToKeepStr: artifactBuildsToKeep
                )
            )
        }

        triggers {
            GenericTrigger(
                genericVariables: [
                    [
                        key: 'PEARZ_WEBHOOK_REPOSITORY',
                        value: webhookRepositoryJsonPath
                    ],
                    [
                        key: 'PEARZ_WEBHOOK_REF',
                        value: '$.ref'
                    ]
                ],
                causeString:
                    "Triggered by ${webhookProviderName} push: " +
                    '$PEARZ_WEBHOOK_REPOSITORY $PEARZ_WEBHOOK_REF',
                tokenCredentialId: 'pearz-github-webhook',
                printContributedVariables: false,
                printPostContent: false,
                regexpFilterText:
                    '$PEARZ_WEBHOOK_REPOSITORY $PEARZ_WEBHOOK_REF',
                regexpFilterExpression: webhookFilterExpression
            )
        }

        environment {
            // Cô lập Gradle theo từng job (không theo workspace). Nhiều job
            // build song song trên cùng agent vốn dùng chung ~/.gradle, nên
            // khi một job gọi `gradle --stop` (Unity gọi lúc dọn dẹp cuối
            // build) sẽ giết luôn daemon đang minify R8 của job khác, làm
            // build hỏng với lỗi "Gradle build daemon has been stopped: stop
            // command received". Mỗi job có GRADLE_USER_HOME riêng thì lệnh
            // stop không ảnh hưởng chéo. Trước đây cache đặt trong
            // $WORKSPACE/.gradle nên `CLEAN_WORKSPACE=true` hoặc Jenkins đổi
            // workspace (`@2`, `@tmp`) là mất cache, khiến build kế tiếp cold
            // từ đầu (tải lại toàn bộ AGP/Kotlin/deps, warm-up R8/AAPT2).
            // Đặt ngoài workspace, gắn với JOB_BASE_NAME, để cache giữ nguyên
            // qua các lần checkout mà vẫn cô lập giữa các job. Unity spawn
            // tiến trình Gradle kế thừa biến môi trường này.
            GRADLE_USER_HOME = "${env.HOME}/.gradle-jenkins/${env.JOB_BASE_NAME}"
            PEARZ_CI_VERSION = "${pearzCiVersion}"
            DRIVE_REMOTE = "${driveRemote}"
            DRIVE_ROOT = "${driveRoot}"
            TELEGRAM_API_URL = "${telegramApiUrl}"
            TELEGRAM_SEND_FILE = "${telegramSendFile}"
            MAC_RCLONE_EXE = "${macRcloneExe}"
            MAC_UNITY_HUB_ROOT = "${macUnityHubRoot}"
            IOS_BUILD_TO_DEVICE = "${iosBuildToDevice}"
        }

        stages {
            stage('Checkout') {
                steps {
                    script {
                        if (!repositoryUrl) {
                            error(
                                'repositoryUrl is required. Configure it in the Jenkins job.'
                            )
                        }

                        // Workspace của Pipeline không luôn xuất hiện trong UI
                        // Jenkins. Cho phép xoá bản checkout/caches cũ theo yêu
                        // cầu của build, trước khi Git checkout lại toàn bộ project.
                        if (params.CLEAN_WORKSPACE?.toString()?.toBoolean()) {
                            echo(
                                'CLEAN_WORKSPACE is enabled; removing the ' +
                                'current job workspace before checkout.'
                            )
                            deleteDir()
                        }

                        def branchSpec = params.GIT_BRANCH?.trim()
                            ? params.GIT_BRANCH.trim()
                            : defaultGitBranch

                        // Chỉ cảnh báo, không chặn: build tay không có ref
                        // webhook, và một lần lệch không đáng để huỷ build.
                        // Nếu dòng này xuất hiện ở một build do webhook kích
                        // hoạt thì bộ lọc trigger đang trỏ sai branch.
                        def webhookRef = env.PEARZ_WEBHOOK_REF?.trim()

                        if (
                            webhookRef &&
                            normalizeGitBranch(webhookRef) !=
                                normalizeGitBranch(branchSpec)
                        ) {
                            echo(
                                "WARNING: webhook reported ${webhookRef} " +
                                "but this build checks out ${branchSpec}."
                            )
                        }

                        // Workspace đã init submodule thì `git fetch` của
                        // superproject mặc định fetch.recurseSubmodules=
                        // on-demand: nó đi fetch mọi commit submodule mà
                        // lịch sử mới trỏ tới, và chết ở "not our ref" nếu
                        // một commit cũ chưa từng được push. Tắt đi; bước
                        // `submodule update` bên dưới vẫn đưa submodule về
                        // đúng commit HEAD trỏ tới. Workspace mới clone chưa
                        // có .git thì bỏ qua.
                        sh '''
                            if [ -d .git ] || [ -f .git ]; then
                                git config fetch.recurseSubmodules false
                            fi
                        '''

                        // Unity trên máy build ghi lại .meta (vd. asset demo của
                        // Feel/Toony Colors) bên trong submodule; lần sau submodule
                        // đổi commit thì `submodule update` của Git plugin chết ở
                        // "Your local changes ... would be overwritten by
                        // checkout". Repo chính không bị vì plugin checkout -f.
                        // Dọn từng submodule đã init về đúng HEAD của nó trước khi
                        // checkout. `git clean` không có -x: giữ file bị ignore
                        // (cache, Library/ nếu có). Repo chính không bị đụng tới.
                        // Lỗi ở đây chỉ cảnh báo; checkout bên dưới vẫn báo lỗi
                        // thật nếu submodule hỏng.
                        sh '''
                            if [ -f .gitmodules ] && { [ -d .git ] || [ -f .git ]; }; then
                                echo "Discarding local changes in initialized submodules before checkout."
                                git submodule foreach --quiet --recursive \
                                    'git reset --hard --quiet && git clean -fd --quiet' \
                                    || echo "WARNING: could not clean submodules; checkout may fail."
                            fi
                        '''

                        checkout([
                            $class: 'GitSCM',
                            branches: [[name: branchSpec]],
                            doGenerateSubmoduleConfigurations: false,
                            extensions: [
                                [
                                    $class: 'CloneOption',
                                    noTags: false,
                                    shallow: false,
                                    reference: '',
                                    timeout: gitTimeoutMinutes
                                ],
                                [
                                    $class: 'CheckoutOption',
                                    timeout: gitTimeoutMinutes
                                ],
                                [
                                    $class: 'SubmoduleOption',
                                    disableSubmodules: false,
                                    parentCredentials: true,
                                    recursiveSubmodules: true,
                                    reference: '',
                                    shallow: false,
                                    timeout: gitTimeoutMinutes,
                                    trackingSubmodules: false
                                ]
                            ],
                            submoduleCfg: [],
                            userRemoteConfigs: [[
                                credentialsId: repositoryCredentialsId,
                                url: repositoryUrl
                            ]]
                        ])

                        sh '''
                            git submodule sync --recursive
                            git submodule update --init --recursive
                        '''

                        pullGitLfsObjects(repositoryCredentialsId)
                    }
                }
            }

            stage('Prepare Build Variables') {
                steps {
                    script {
                        env.UNITY_PROJECT_PATH = unityProjectPath
                            ? "${env.WORKSPACE}/${unityProjectPath}"
                            : env.WORKSPACE
                        // Project cũ đặt Unity ở gốc repository: nếu thư mục
                        // con được cấu hình không có project thì dùng gốc.
                        if (
                            unityProjectPath &&
                            !fileExists("${env.UNITY_PROJECT_PATH}/ProjectSettings/ProjectVersion.txt") &&
                            fileExists("${env.WORKSPACE}/ProjectSettings/ProjectVersion.txt")
                        ) {
                            echo "No Unity project in '${unityProjectPath}'; using the repository root."
                            env.UNITY_PROJECT_PATH = env.WORKSPACE
                        }
                        env.UNITY_VERSION = readUnityEditorVersion(
                            env.UNITY_PROJECT_PATH
                        )

                        def kernelName = sh(
                            script: 'uname -s',
                            returnStdout: true
                        ).trim()

                        if (kernelName != 'Darwin') {
                            error(
                                "Unsupported Jenkins agent OS: ${kernelName}. " +
                                'PearzCI mobile builds require a macOS agent.'
                            )
                        }

                        env.NODE_OS = 'macOS'
                        env.RCLONE_EXE = env.MAC_RCLONE_EXE
                        env.UNITY_HUB_ROOT = env.MAC_UNITY_HUB_ROOT

                        // Artifact name precedence:
                        // 1. Explicit Jenkins PRODUCT_NAME override.
                        // 2. Unity Project Settings productName.
                        // Do not fall back to JOB_BASE_NAME: the job name is
                        // an operational label and may differ from the app.
                        def configuredProductName = params.PRODUCT_NAME
                            ?.toString()?.trim() ?: ''
                        def projectProductName = configuredProductName
                            ? ''
                            : readUnityProductName(env.UNITY_PROJECT_PATH)
                        def outputName = configuredProductName ?: projectProductName

                        if (!outputName) {
                            error(
                                'PRODUCT_NAME is empty and Unity Project ' +
                                'Settings has no productName. Set PRODUCT_NAME ' +
                                'or define productName in ProjectSettings.asset.'
                            )
                        }

                        outputName = outputName.replaceAll(
                            '[<>:"\\\\/|?*]',
                            '_'
                        )

                        if (!outputName.trim()) {
                            error(
                                'The resolved product name contains only ' +
                                'invalid filename characters.'
                            )
                        }

                        env.PEARZ_PRODUCT_NAME = outputName
                        // Tên app truyền vào Unity (PlayerSettings.productName):
                        // chỉ khi Jenkins điền PRODUCT_NAME, giữ nguyên ký tự.
                        // Không dùng outputName: nó đã đổi ký tự cho tên file
                        // (':' => '_'), ghi đè vào productName làm tên app
                        // dưới icon iOS / tab WebGL bị sai. Trống => Unity giữ
                        // productName của project.
                        env.PEARZ_UNITY_PRODUCT_NAME = configuredProductName
                        env.PEARZ_PRODUCT_NAME_SOURCE = configuredProductName
                            ? 'Jenkins PRODUCT_NAME'
                            : 'Unity Project Settings productName'

                        // APP_VERSION bắt buộc: nó quyết định thư mục Drive
                        // của build, nên để trống sẽ không biết đặt artifact
                        // vào đâu. Chỉ gồm số và dấu chấm để hợp lệ cả với
                        // CFBundleShortVersionString của iOS.
                        def appVersion = params.APP_VERSION?.toString()?.trim() ?: ''
                        if (!(appVersion ==~ /[0-9]+(\.[0-9]+)*/)) {
                            error(
                                'APP_VERSION is required and must contain only ' +
                                "digits and dots, for example 1.0.0 (got '${appVersion}')."
                            )
                        }
                        env.PEARZ_APP_VERSION = appVersion
                        // Chỉ được bật sau khi pearzDrive.upload xác minh file
                        // trên Drive; tránh một biến môi trường có sẵn làm xoá
                        // output khi upload của build hiện tại đã hỏng.
                        env.PEARZ_ARTIFACT_UPLOADED = 'false'

                        def artifactBuildNumber = env.BUILD_NUMBER
                        env.ARTIFACT_BUILD_NUMBER = artifactBuildNumber

                        env.OUTPUT_EXTENSION = isWebGL
                            ? 'web'
                            : isIos
                            ? 'ipa'
                            : (params.BUILD_APP_BUNDLE ? 'aab' : 'apk')
                        // Giữ một artifact Android duy nhất trong workspace để
                        // mỗi APK/AAB mới ghi đè file trước. Jenkins archive
                        // lưu riêng theo từng build nên vẫn còn lịch sử.
                        env.OUTPUT_FILE_NAME = !isIos
                            ? "${outputName}.${env.OUTPUT_EXTENSION}"
                            : "${outputName}-${artifactBuildNumber}.${env.OUTPUT_EXTENSION}"
                        // Trên Drive tên file kèm version nhưng không kèm số
                        // build (MyGame_1.0.0.apk): build lại cùng version sẽ
                        // ghi đè APK/AAB/IPA cũ thay vì đẻ thêm file. Lịch sử
                        // từng build vẫn nằm trong Jenkins archive.
                        env.DRIVE_OUTPUT_FILE_NAME =
                            "${outputName}_${appVersion}.${env.OUTPUT_EXTENSION}"
                        def buildFolder = isWebGL ? 'WebGL' : (isIos ? 'iOS' : 'Android')
                        // WebGL: OUTPUT_PATH là thư mục site deploy nguyên
                        // lên Cloudflare Pages; metadata/log nằm cạnh nó.
                        env.OUTPUT_PATH = isWebGL
                            ? "${env.WORKSPACE}/Builds/WebGL/site"
                            : "${env.WORKSPACE}/Builds/${buildFolder}/${env.OUTPUT_FILE_NAME}"
                        env.BUILD_INFO_FILE_NAME = "${outputName}_BUILD_INFO.txt"
                        env.BUILD_INFO_PATH =
                            "${env.WORKSPACE}/Builds/${buildFolder}/${env.BUILD_INFO_FILE_NAME}"
                        env.METADATA_PATH = "${env.WORKSPACE}/Builds/${buildFolder}/build-metadata.json"
                        env.MAPPING_PATH = "${env.WORKSPACE}/Builds/${buildFolder}/mapping.txt"
                        env.BUILD_LOG_PATH = "${env.WORKSPACE}/Builds/${buildFolder}/unity-build.log"
                        env.UPLOAD_LOG_PATH = "${env.WORKSPACE}/Builds/${buildFolder}/upload.log"
                        if (isIos) {
                            env.IOS_PROJECT_PATH = "${env.WORKSPACE}/Builds/iOS/Unity-iPhone"
                            env.ARCHIVE_PATH = "${env.WORKSPACE}/Builds/iOS/Unity-iPhone.xcarchive"
                            env.EXPORT_PATH = "${env.WORKSPACE}/Builds/iOS/export"
                            env.XCODEBUILD_LOG_PATH = "${env.WORKSPACE}/Builds/iOS/xcodebuild.log"
                            env.DERIVED_DATA_PATH = "${env.WORKSPACE}/Builds/iOS/DerivedData"
                        }
                        env.BUILD_VERSION = "${appVersion}-${artifactBuildNumber}"
                        // Mỗi version một thư mục, APK/AAB/IPA dùng chung:
                        // JenkinsBuild/<Job>/1.0.0/MyGame_1.0.0.apk. Đổi APP_VERSION
                        // thì tạo thư mục mới; build lại version cũ thì ghi đè.
                        // Build info và mapping có hậu tố loại artifact để APK
                        // và AAB cùng version không đè lên nhau.
                        env.DRIVE_DIRECTORY =
                            "${env.DRIVE_REMOTE}:${env.DRIVE_ROOT}/" +
                            "${env.JOB_BASE_NAME}/${appVersion}"
                        env.DRIVE_FILE_PATH =
                            "${env.DRIVE_DIRECTORY}/${env.DRIVE_OUTPUT_FILE_NAME}"
                        env.DRIVE_BUILD_INFO_FILE_NAME =
                            "${outputName}_${env.OUTPUT_EXTENSION.toUpperCase()}_BUILD_INFO.txt"
                        env.DRIVE_BUILD_INFO_PATH =
                            "${env.DRIVE_DIRECTORY}/${env.DRIVE_BUILD_INFO_FILE_NAME}"
                        env.DRIVE_MAPPING_PATH =
                            "${env.DRIVE_DIRECTORY}/mapping-${env.OUTPUT_EXTENSION}.txt"

                        env.GIT_COMMIT_SHORT = sh(
                            script: 'git rev-parse --short HEAD',
                            returnStdout: true
                        ).trim()
                        env.GIT_COMMIT_MESSAGE = sh(
                            script: 'git log -1 --pretty=%s',
                            returnStdout: true
                        ).trim()
                        env.GIT_COMMIT_AUTHOR = sh(
                            script: 'git log -1 --pretty=%an',
                            returnStdout: true
                        ).trim()

                        env.PEARZCI_GIT_COMMIT = sh(
                            script: 'git rev-parse HEAD',
                            returnStdout: true
                        ).trim()

                        env.GIT_CHANGES = pearzGitChanges.collectGitChanges(telegramMaxCommits)
                    }
                }
            }

            // 'Show Parameters' đã gộp vào đây để bớt cột Stage View: in
            // tham số trước, rồi validate Unity ngay trong cùng một stage.
            stage('Validate Unity') {
                steps {
                    echo "NODE_OS = ${env.NODE_OS}"
                    echo "PRODUCT_NAME = ${env.PEARZ_PRODUCT_NAME} (${env.PEARZ_PRODUCT_NAME_SOURCE})"
                    echo "GIT_BRANCH = ${params.GIT_BRANCH}"
                    echo "UNITY_VERSION = ${env.UNITY_VERSION}"
                    echo "OUTPUT_PATH = ${env.OUTPUT_PATH}"
                    script {
                        if (isWebGL) {
                            echo "WEB_DOMAIN = ${web.domain}"
                        } else {
                            echo "DRIVE_FILE_PATH = ${env.DRIVE_FILE_PATH}"
                        }
                    }
                    echo "GIT_COMMIT_SHORT = ${env.GIT_COMMIT_SHORT}"

                    script {
                        if (isIos) {
                            echo "XCODE_CONFIGURATION = ${params.XCODE_CONFIGURATION}"
                            echo "IOS_BUILD_TO_DEVICE = ${env.IOS_BUILD_TO_DEVICE}"
                            echo "UPLOAD_TO_TESTFLIGHT = ${uploadToTestFlight}"
                        }

                        def telegramConfig =
                            "${params.TELEGRAM_CHANNEL ?: ''}".trim()
                        def telegramTargets = telegramConfig
                            ? telegramConfig
                                .split(';')
                                .count { it.trim() }
                            : 0

                        echo "TELEGRAM_CHANNEL targets = ${telegramTargets}"

                        def unityExe = "${env.UNITY_HUB_ROOT}/${env.UNITY_VERSION}" +
                            '/Unity.app/Contents/MacOS/Unity'

                        env.UNITY_EXE = unityExe
                        echo "Unity path: ${unityExe}"

                        if (!fileExists(unityExe)) {
                            error("Unity not found: ${unityExe}")
                        }

                        sh "\"${unityExe}\" -version"
                        if (isIos) {
                            sh 'xcodebuild -version'
                        }
                        if (isWebGL) {
                            pearzWebGL.validateAgent()
                        }
                        // Mọi nền tảng: dự án bật pullOnBuild thì level trong
                        // kho được đưa vào workspace trước khi Unity build.
                        pearzWebGL.pullLevels(config)

                    }
                }
            }

            stage('Build Unity Android') {
                when { expression { isAndroid } }
                options {
                    timeout(time: 60, unit: 'MINUTES')
                }

                steps {
                    script {
                        stopIfSuperseded()
                        // APP_VERSION (bắt buộc) là base version; CI_BUILD_NUMBER
                        // luôn được nối vào để tester nhận biết chính xác bản
                        // build.
                        def ciAppVersion = env.PEARZ_APP_VERSION
                        def androidVersionCode = '1'
                        // ANDROID_VERSION_CODE tuỳ chọn: điền thì dùng đúng số
                        // đó cho cả APK lẫn AAB thay vì code 1 / bộ đếm AAB.
                        def requestedVersionCode =
                            params.ANDROID_VERSION_CODE?.toString()?.trim() ?: ''

                        if (requestedVersionCode) {
                            if (!(requestedVersionCode ==~ /[1-9][0-9]{0,9}/) ||
                                requestedVersionCode.toLong() > Integer.MAX_VALUE) {
                                error(
                                    'ANDROID_VERSION_CODE must be a positive ' +
                                    "integer (got '${requestedVersionCode}')."
                                )
                            }
                            androidVersionCode = requestedVersionCode
                            echo "Android version code from ANDROID_VERSION_CODE: ${androidVersionCode}"

                            // AAB điền tay mà vượt bộ đếm thì đẩy bộ đếm lên
                            // theo, để lần sau để trống không cấp lại số cũ
                            // mà Google Play đã nhận.
                            if (params.BUILD_APP_BUNDLE?.toString()?.toBoolean() &&
                                requestedVersionCode.toInteger() >= pearzAndroid.readNextAabVersionCode()) {
                                env.AAB_VERSION_CODE = androidVersionCode
                            }
                        } else if (params.BUILD_APP_BUNDLE?.toString()?.toBoolean()) {
                            androidVersionCode = pearzAndroid.readNextAabVersionCode().toString()
                            env.AAB_VERSION_CODE = androidVersionCode
                            echo(
                                'AAB version code reserved from the ' +
                                "per-job counter: ${androidVersionCode}"
                            )
                        }

                        echo "Android APP_VERSION base passed to Unity: ${ciAppVersion}"
                        echo "Android CI build number passed to Unity: ${env.ARTIFACT_BUILD_NUMBER}"
                        echo "Android version code passed to Unity: ${androidVersionCode}"

                        // APK để version code cố định = 1. Tester nhận biết
                        // bản đang cài qua version name (BUILD_VERSION), không
                        // cần code tăng dần; code cố định còn cho cài đè qua lại
                        // giữa các bản APK mà không bị Android chặn downgrade.
                        // AAB dùng bộ đếm riêng, không bị các APK test xen kẽ
                        // làm nhảy version code trên Google Play.
                        // File symbols native (libil2cpp/libunity) Unity sinh
                        // cạnh AAB/APK được đổi tên kèm version + version code
                        // ở 'Verify & Archive Artifact' để tự giải stack crash.
                        def outputBaseName = env.DRIVE_OUTPUT_FILE_NAME
                            .replaceFirst(/\.[^.]+$/, '')
                        env.SYMBOLS_FILE_NAME =
                            "${outputBaseName}_v${androidVersionCode}-symbols.zip"
                        env.SYMBOLS_PATH =
                            "${env.WORKSPACE}/Builds/Android/${env.SYMBOLS_FILE_NAME}"
                        env.DRIVE_SYMBOLS_PATH =
                            "${env.DRIVE_DIRECTORY}/${env.SYMBOLS_FILE_NAME}"

                        withEnv([
                            "OUTPUT_PATH=${env.OUTPUT_PATH}",
                            "APP_VERSION=${ciAppVersion}",
                            "CI_BUILD_NUMBER=${env.ARTIFACT_BUILD_NUMBER}",
                            "ANDROID_VERSION_CODE=${androidVersionCode}",
                            "DEVELOPMENT_BUILD=${params.DEVELOPMENT_BUILD ?: false}",
                            // Trống = mặc định (Public cho AAB không Development).
                            "ANDROID_CREATE_SYMBOLS=${params.ANDROID_CREATE_SYMBOLS ?: ''}",
                            // Job không khai tham số thì null -> false (giữ cache).
                            "CLEAN_ADDRESSABLES=${params.CLEAN_ADDRESSABLES?.toString()?.toBoolean() ?: false}",
                            // Bundle ID is always sourced from Unity Project Settings.
                            'BUNDLE_IDENTIFIER='
                        ]) {
                            pearzUnity.run('Android', 'BuildAndroid')
                        }
                    }
                }
            }

            stage('Build Unity WebGL') {
                when { expression { isWebGL } }
                options {
                    timeout(time: 90, unit: 'MINUTES')
                }

                steps {
                    script {
                        stopIfSuperseded()
                        pearzWebGL.buildUnity(web)
                    }
                }
            }

            stage('Build Unity iOS') {
                when { expression { isIos } }
                options { timeout(time: 60, unit: 'MINUTES') }
                steps {
                    script {
                        stopIfSuperseded()
                        // CFBundleVersion phải tăng sau mỗi lần nộp, nếu không
                        // App Store Connect từ chối vì trùng build. Param để
                        // trống thì Unity giữ nguyên số của project, nên lấy
                        // BUILD_NUMBER của Jenkins làm mặc định.
                        // APP_VERSION thì không ép: CFBundleShortVersionString
                        // chỉ được gồm số và dấu chấm, mà BUILD_VERSION có
                        // dạng 1.0.0-42 nên sẽ bị Apple loại.
                        def iosBuildNumber =
                            params.IOS_BUILD_NUMBER?.toString()?.trim() ?:
                            env.ARTIFACT_BUILD_NUMBER
                        // Bản store (IPA app-store) được biên dịch với RELEASE
                        // như AAB; device build và export ad-hoc/development
                        // thì không. Xem pearzIos.isStoreExport.
                        def iosStoreBuild = !iosBuildToDevice &&
                            pearzIos.isStoreExport(pearzIos.exportOptionsPath(config))
                        echo "iOS store build (RELEASE define): ${iosStoreBuild}"
                        // BuildEntry đọc marker này để gỡ capability In-App
                        // Purchase khi export cho device build. Marker phải nằm
                        // trong thư mục project Unity (BuildEntry tìm ở đó), không
                        // phải gốc workspace: hai chỗ khác nhau khi đặt
                        // unityProjectPath.
                        withEnv(["PEARZ_IOS_DEVICE_MARKER=${env.UNITY_PROJECT_PATH}/.pearz-ci-ios-device-build"]) {
                            sh(iosBuildToDevice
                                ? ': > "$PEARZ_IOS_DEVICE_MARKER"'
                                : 'rm -f "$PEARZ_IOS_DEVICE_MARKER"')
                            try {
                                withEnv([
                                    "OUTPUT_PATH=${env.IOS_PROJECT_PATH}",
                                    "PRODUCT_NAME=${env.PEARZ_UNITY_PRODUCT_NAME ?: ''}",
                                    'BUNDLE_IDENTIFIER=',
                                    "SCRIPTING_DEFINE_SYMBOLS=${params.SCRIPTING_DEFINE_SYMBOLS ?: ''}",
                                    "APP_VERSION=${env.PEARZ_APP_VERSION}",
                                    // Cho pearz-build-info.txt ("1.0.0-42"), như Android.
                                    "CI_BUILD_NUMBER=${env.ARTIFACT_BUILD_NUMBER}",
                                    "IOS_BUILD_NUMBER=${iosBuildNumber}",
                                    "IOS_BUILD_TO_DEVICE=${iosBuildToDevice}",
                                    "PEARZ_STORE_BUILD=${iosStoreBuild}",
                                    "IL2CPP_CODE_GENERATION=${params.IL2CPP_CODE_GENERATION ?: ''}",
                                    "MANAGED_STRIPPING_LEVEL=${params.MANAGED_STRIPPING_LEVEL ?: ''}",
                                    "CLEAN_ADDRESSABLES=${params.CLEAN_ADDRESSABLES?.toString()?.toBoolean() ?: false}",
                                    // Job không khai tham số này thì params trả null;
                                    // nội suy thẳng sẽ thành chuỗi "null" và BuildEntry
                                    // từ chối. Rỗng = giữ Project Settings.
                                    "STRIP_ENGINE_CODE=${params.STRIP_ENGINE_CODE == null ? '' : params.STRIP_ENGINE_CODE}"
                                ]) {
                                    pearzUnity.run('iOS', 'BuildIOS')
                                }
                            } finally {
                                sh 'rm -f "$PEARZ_IOS_DEVICE_MARKER"'
                            }
                        }

                        pearzIos.readIosVersionFromXcodeProject()

                        // 'Remove duplicate AppLovin SPM dependency' đã gộp vào
                        // đây để bớt cột Stage View: chạy ngay sau khi Unity sinh
                        // Xcode project, cùng điều kiện iOS. Script Ruby nằm ở
                        // resources thay vì nhúng base64 vào Groovy — bản nhúng
                        // từng tồn tại hai bản lệch nhau một ký tự mà không ai
                        // đọc ra được, vì base64 thì mắt thường không diff nổi.
                        // Chỉ gỡ package LÕI AppLovin-MAX-Swift-Package. Adapter qua
                        // SPM (AppLovin-MAX-Swift-Package-<Network>, EDM4U >= 1.2.187)
                        // thì script dừng build: gỡ chúng làm app mất toàn bộ mediation.
                        withEnv([
                            "PEARZ_APPLOVIN_SCRIPT=${pearzScript.resource('remove-applovin-spm.rb')}"
                        ]) {
                            sh '''
                                set -eu
                                xcodeproj_path="$IOS_PROJECT_PATH/Unity-iPhone.xcodeproj"
                                pbxproj_path="$xcodeproj_path/project.pbxproj"
                                pods_applovin_path="$IOS_PROJECT_PATH/Pods/AppLovinSDK"

                                if [ ! -f "$pbxproj_path" ] || [ ! -d "$pods_applovin_path" ]; then
                                    echo 'AppLovin SPM cleanup skipped: CocoaPods AppLovinSDK was not found.'
                                    exit 0
                                fi
                                if ! grep -Fiq 'applovin-max-swift-package' "$pbxproj_path"; then
                                    echo 'AppLovin SPM cleanup skipped: no AppLovin Swift package reference found.'
                                    exit 0
                                fi

                                ruby "$PEARZ_APPLOVIN_SCRIPT" "$xcodeproj_path"

                                if grep -Fiq 'applovin-max-swift-package' "$pbxproj_path"; then
                                    echo 'ERROR: AppLovin Swift package reference remains after cleanup.'
                                    exit 1
                                fi
                                echo 'Removed duplicate AppLovin core Swift package; using CocoaPods AppLovinSDK.'
                            '''
                        }
                    }
                }
            }

            stage('Archive and Export IPA') {
                when { expression { isIos && !iosBuildToDevice } }
                options { timeout(time: 45, unit: 'MINUTES') }
                steps {
                    script {
                        def exportOptionsPath = pearzIos.exportOptionsPath(config)
                        def developmentTeam = pearzIos.developmentTeam(config)
                        def profileSpecifier = config.get('iosProvisioningProfileSpecifier', params.IOS_PROVISIONING_PROFILE_SPECIFIER ?: '').toString().trim()
                        def xcodeConfiguration = config.get('xcodeConfiguration', params.XCODE_CONFIGURATION ?: 'Release').toString().trim()
                        if (exportOptionsPath && !fileExists(exportOptionsPath)) {
                            error("IOS_EXPORT_OPTIONS_PLIST_PATH is not readable: ${exportOptionsPath}")
                        }
                        if (!exportOptionsPath) {
                            // Automatic signing resolves the provisioning profile from
                            // the project's bundle ID. This generic export file is safe
                            // to share across every app in the same Apple organization.
                            exportOptionsPath = 'PearzCI-ExportOptions-Automatic.plist'
                            writeFile(
                                file: exportOptionsPath,
                                encoding: 'UTF-8',
                                text: '''<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>method</key>
    <string>app-store</string>
    <key>signingStyle</key>
    <string>automatic</string>
</dict>
</plist>
'''
                            )
                            echo "No IOS_EXPORT_OPTIONS_PLIST_PATH set; using generated automatic-signing options: ${exportOptionsPath}"
                        }
                        // Upload TestFlight bằng tài khoản Xcode export lại từ
                        // archive với đúng options này (thêm destination=upload).
                        env.IOS_EXPORT_OPTIONS_USED = exportOptionsPath
                        // Mặc định khai không dùng mã hoá ngoài loại được miễn
                        // (HTTPS, mã hoá của iOS) để TestFlight không kẹt ở
                        // Missing Compliance. Game dùng mã hoá riêng thì đặt
                        // iosUsesNonExemptEncryption: true để trả lời tay.
                        def usesNonExemptEncryption = config.get(
                            'iosUsesNonExemptEncryption', false
                        ).toString().trim().toBoolean()
                        withEnv(["IOS_EXPORT_OPTIONS=${exportOptionsPath}", "IOS_DEVELOPMENT_TEAM=${developmentTeam}", "IOS_PROFILE_SPECIFIER=${profileSpecifier}", "XCODE_CONFIGURATION=${xcodeConfiguration}", "IOS_USES_NON_EXEMPT_ENCRYPTION=${usesNonExemptEncryption}"]) {
                            sh '''
                                set -eu
                                [ -d "$IOS_PROJECT_PATH/Unity-iPhone.xcodeproj" ]
                                # Khoá đã có trong Info.plist (game tự đặt) thì giữ.
                                info_plist="$IOS_PROJECT_PATH/Info.plist"
                                if [ "$IOS_USES_NON_EXEMPT_ENCRYPTION" != true ] && \
                                    ! /usr/libexec/PlistBuddy -c 'Print :ITSAppUsesNonExemptEncryption' "$info_plist" >/dev/null 2>&1; then
                                    /usr/libexec/PlistBuddy -c 'Add :ITSAppUsesNonExemptEncryption bool false' "$info_plist"
                                    echo 'Info.plist: ITSAppUsesNonExemptEncryption = NO'
                                fi
                                rm -rf "$ARCHIVE_PATH" "$EXPORT_PATH" "$XCODEBUILD_LOG_PATH"
                                mkdir -p "$EXPORT_PATH"
                                # In log cả khi xcodebuild hỏng: set -e dừng script
                                # trước mọi lệnh cat đặt sau nó.
                                trap '[ ! -f "$XCODEBUILD_LOG_PATH" ] || cat "$XCODEBUILD_LOG_PATH"' EXIT
                                # Project có CocoaPods (EDM4U) thì Unity sinh
                                # workspace; archive từ .xcodeproj sẽ thiếu Pods.
                                # Tham số đi qua "$@" để đường dẫn/tên profile có
                                # dấu cách không bị tách.
                                if [ -d "$IOS_PROJECT_PATH/Unity-iPhone.xcworkspace" ]; then
                                    set -- -workspace "$IOS_PROJECT_PATH/Unity-iPhone.xcworkspace"
                                else
                                    set -- -project "$IOS_PROJECT_PATH/Unity-iPhone.xcodeproj"
                                fi
                                # -allowProvisioningUpdates: automatic signing tự
                                # tạo/tải profile bằng Apple ID trong Xcode >
                                # Settings > Accounts; không có cờ này thì máy chưa
                                # có sẵn profile sẽ lỗi "requires a provisioning profile".
                                set -- "$@" -scheme Unity-iPhone -configuration "$XCODE_CONFIGURATION" -archivePath "$ARCHIVE_PATH" -allowProvisioningUpdates archive
                                # withEnv với giá trị rỗng sẽ unset biến, nên
                                # phải dùng ${VAR:-} kẻo set -u giết script.
                                [ -z "${IOS_DEVELOPMENT_TEAM:-}" ] || set -- "$@" "DEVELOPMENT_TEAM=$IOS_DEVELOPMENT_TEAM"
                                # Unity mặc định xuất project ký Manual (bỏ chọn
                                # "Automatically Sign"); không có profile thì ép
                                # Automatic như stage cài lên máy, nếu không Xcode
                                # báo "requires a provisioning profile". Archive ký
                                # Apple Development; export mới ký lại bản phát hành.
                                # Profile đã đặt trong Unity Player Settings thì giữ.
                                # Đọc ProjectSettings.asset chứ không đọc pbxproj:
                                # pbxproj có dòng PROVISIONING_PROFILE khác rỗng ở
                                # target khác dù Unity không đặt profile nào.
                                unity_settings="$UNITY_PROJECT_PATH/ProjectSettings/ProjectSettings.asset"
                                if [ -n "${IOS_PROFILE_SPECIFIER:-}" ]; then
                                    set -- "$@" CODE_SIGN_STYLE=Manual "PROVISIONING_PROFILE_SPECIFIER=$IOS_PROFILE_SPECIFIER"
                                elif grep -qE '^ *iOSManualSigningProvisioningProfileID: *[^[:space:]]' "$unity_settings" 2>/dev/null; then
                                    echo 'Unity Player Settings name an iOS provisioning profile; keeping its signing settings.'
                                else
                                    set -- "$@" CODE_SIGN_STYLE=Automatic "CODE_SIGN_IDENTITY=Apple Development" PROVISIONING_PROFILE_SPECIFIER=
                                fi
                                echo "xcodebuild $1 $2"
                                xcodebuild "$@" > "$XCODEBUILD_LOG_PATH" 2>&1
                                xcodebuild -exportArchive -allowProvisioningUpdates -archivePath "$ARCHIVE_PATH" -exportOptionsPlist "$IOS_EXPORT_OPTIONS" -exportPath "$EXPORT_PATH" >> "$XCODEBUILD_LOG_PATH" 2>&1
                                ipa=$(find "$EXPORT_PATH" -maxdepth 1 -type f -name '*.ipa' -print -quit)
                                [ -n "$ipa" ]
                                cp "$ipa" "$OUTPUT_PATH"
                            '''
                        }
                    }
                }
            }

            stage('Build and Install on iOS Device') {
                when { expression { isIos && iosBuildToDevice } }
                options { timeout(time: 45, unit: 'MINUTES') }
                steps {
                    script {
                        def deviceUdid = config.get(
                            'iosDeviceUdid', params.IOS_DEVICE_UDID ?: ''
                        ).toString().trim()
                        // Device build cần profile DEVELOPMENT, còn export IPA
                        // cần profile DISTRIBUTION — hai loại khác nhau. Nên có
                        // key riêng iosDeviceProvisioningProfileSpecifier để set
                        // sẵn cả hai trong script; nếu không đặt thì lùi về key
                        // chung iosProvisioningProfileSpecifier rồi tới param.
                        // Cả ba đều trống thì để rỗng: sh bên dưới tự suy tên
                        // profile Xcode-managed từ bundle id, nên job thường
                        // không cần khai báo profile ở đâu cả.
                        def profileSpecifier = config.get(
                            'iosDeviceProvisioningProfileSpecifier',
                            config.get(
                                'iosProvisioningProfileSpecifier',
                                params.IOS_PROVISIONING_PROFILE_SPECIFIER ?: ''
                            )
                        ).toString().trim()
                        def destinationTimeout = config.get(
                            'iosDestinationTimeoutSeconds', 300
                        ).toString().trim()
                        // Device build ký bằng 'Apple Development' + profile đã
                        // cài và luôn ở cấu hình Debug; XCODE_CONFIGURATION chỉ
                        // áp dụng cho export IPA. IOS_DEVELOPMENT_TEAM không bắt
                        // buộc: chỉ dùng khi tự tạo profile, trống thì lấy từ
                        // chứng chỉ Apple Development.
                        def xcodeConfiguration = 'Debug'

                        if (!(destinationTimeout ==~ /[1-9][0-9]*/)) {
                            error(
                                'iosDestinationTimeoutSeconds must be a ' +
                                'positive integer, for example 300.'
                            )
                        }

                        // IOS_DEVICE_UDID để trống thì sh bên dưới tự dò iPhone
                        // đang cắm; chỉ khi 0 hoặc >1 máy mới cần điền tay.

                        withEnv([
                            "IOS_DEVICE_UDID=${deviceUdid}",
                            "XCODE_CONFIGURATION=${xcodeConfiguration}",
                            "IOS_PROFILE_SPECIFIER=${profileSpecifier}",
                            "IOS_DESTINATION_TIMEOUT=${destinationTimeout}",
                            // Chỉ dùng khi phải nhờ Xcode tự tạo profile.
                            "IOS_DEVELOPMENT_TEAM=${pearzIos.developmentTeam(config)}"
                        ]) {
                            pearzScript.run('ios-device-install.sh')
                        }
                    }
                }
            }

            // 'Read Build Metadata' và 'Archive Artifact' đã gộp vào đây để bớt
            // cột Stage View. Read Build Metadata vốn chỉ chạy cho Android nên
            // giữ nguyên bằng guard isAndroid bên trong.
            stage('Verify & Archive Artifact') {
                when { expression { !isIos || !iosBuildToDevice } }
                steps {
                    script {
                        if (!fileExists(env.OUTPUT_PATH)) {
                            error(
                                "Build artifact not found: ${env.OUTPUT_PATH}"
                            )
                        }

                        env.BUILD_INFO_FOUND = 'false'

                        if (isAndroid) {
                            // SDK cũ có thể sinh BUILD_INFO.txt, nhưng không
                            // phải project nào cũng cài SDK đó. Giữ file thật
                            // nếu có; nếu không thì tạo bản tối giản từ
                            // build-metadata.json để Verify/Drive vẫn hoạt động.
                            pearzBuildMetadata.read()
                            env.BUILD_INFO_FOUND =
                                pearzAndroid.ensureAndroidBuildInfo() ? 'true' : 'false'
                            pearzAndroid.collectSymbols()
                        } else if (isIos) {
                            env.BUILD_INFO_FOUND =
                                pearzIos.resolveIosBuildInfo() ? 'true' : 'false'
                        } else if (isWebGL && !fileExists("${env.OUTPUT_PATH}/Build")) {
                            error("WebGL output has no Build folder: ${env.OUTPUT_PATH}")
                        }

                        echo "Build artifact created successfully: ${env.OUTPUT_PATH}"

                        archiveArtifacts(
                            artifacts: isWebGL
                                ? 'Builds/WebGL/build-metadata.json,Builds/WebGL/unity-build.log'
                                : isIos
                                ? "Builds/iOS/${env.OUTPUT_FILE_NAME},Builds/iOS/${env.BUILD_INFO_FILE_NAME},Builds/iOS/build-metadata.json,Builds/iOS/unity-build.log,Builds/iOS/xcodebuild.log"
                                // APK/AAB chỉ tồn tại tạm để upload Drive và
                                // gửi Telegram; không archive lại trên Mac.
                                : "Builds/Android/${env.BUILD_INFO_FILE_NAME},Builds/Android/build-metadata.json,Builds/Android/mapping.txt,Builds/Android/${env.SYMBOLS_FILE_NAME},Builds/Android/unity-build.log",
                            allowEmptyArchive: true,
                            fingerprint: true,
                            onlyIfSuccessful: true
                        )
                    }
                }
            }

            // Upload bundle Addressables remote (ServerData/<Target>/) lên
            // Cloudflare R2 trước khi APK/link tới tay tester; thiếu bundle
            // thì game kẹt chờ tải. Game tự cung cấp
            // tools/upload-remote-content.sh ở gốc repo (rclone, chỉ copy
            // thêm, không xoá). Game không có script thì bỏ qua để các game
            // khác dùng chung pipeline không bị ảnh hưởng. Upload lỗi thì job
            // đỏ ở đây, trước khi gửi APK hoặc Telegram.
            stage('Upload Remote Content') {
                when {
                    expression {
                        (isAndroid || isIos || isWebGL) &&
                            fileExists('tools/upload-remote-content.sh')
                    }
                }
                options { timeout(time: 30, unit: 'MINUTES') }
                steps {
                    script {
                        String remoteContentTarget =
                            isWebGL ? 'WebGL' : (isIos ? 'iOS' : 'Android')
                        // Credential 'pearz-cdn-upload': Username = R2 Access
                        // Key ID, Password = Secret.
                        withCredentials([
                            usernamePassword(
                                credentialsId: 'pearz-cdn-upload',
                                usernameVariable: 'R2_ACCESS_KEY_ID',
                                passwordVariable: 'R2_SECRET_ACCESS_KEY'
                            )
                        ]) {
                            sh "bash tools/upload-remote-content.sh '${remoteContentTarget}'"
                        }
                    }
                }
            }

            // Cài APK vừa build lên máy Android qua adb (USB hoặc Wireless
            // debugging đã pair, adb tự kết nối qua mDNS). Không có máy nào
            // đang kết nối thì bỏ qua, build vẫn SUCCESS. Cài lỗi (sai chữ
            // ký, máy từ chối...) chỉ đánh UNSTABLE để upload và Telegram vẫn
            // chạy.
            stage('Install on Android Device') {
                when { expression { isAndroid && androidInstallToDevice } }
                options { timeout(time: 10, unit: 'MINUTES') }
                steps {
                    script {
                        pearzAndroid.installOnConnectedDevices(
                            configuredAdbExe,
                            androidDeviceSerial
                        )
                    }
                }
            }

            // Các stage 'Validate rclone', 'Verify Google Drive Upload',
            // 'Create Public Link' và 'Archive Notification Artifacts' đã gộp
            // hết vào đây để bớt cột Stage View. Đánh đổi: hỏng ở bất kỳ bước
            // Drive nào cũng hiện đỏ chung một cột, không định vị ngay được bước
            // nào — xem log của stage để biết chi tiết.
            stage('Deploy to Cloudflare Pages') {
                when { expression { isWebGL } }
                options { timeout(time: 30, unit: 'MINUTES') }
                steps {
                    script {
                        pearzWebGL.deploy(web)
                    }
                }
            }

            stage('Upload to Google Drive') {
                when { expression { !isWebGL && (!isIos || !iosBuildToDevice) } }
                options {
                    timeout(time: 30, unit: 'MINUTES')
                }
                steps {
                    script {
                        pearzDrive.upload(isIos)
                        // Chỉ dọn APK/AAB cục bộ sau khi Drive đã xác minh
                        // artifact chính. Post action chạy sau Telegram, nên
                        // file vẫn còn để đính kèm vào tin nhắn khi cần.
                        env.PEARZ_ARTIFACT_UPLOADED = 'true'
                    }
                }
            }

            // Chạy sau khi IPA đã nằm trên Drive: upload TestFlight hỏng thì
            // vẫn còn bản build tải về được, và message Telegram vẫn có link.
            stage('Upload to TestFlight') {
                when {
                    expression {
                        isIos && !iosBuildToDevice && uploadToTestFlight
                    }
                }
                options { timeout(time: 60, unit: 'MINUTES') }
                steps {
                    script {
                        // Có API key thì altool; không có thì để Xcode upload
                        // bằng Apple ID trong Xcode > Settings > Accounts, như
                        // nút Distribute App của Organizer.
                        if (appStoreConnectKeyId || appStoreConnectIssuerId) {
                            pearzIos.uploadIpaToTestFlight(
                                appStoreConnectApiKeyCredentialsId,
                                appStoreConnectKeyId,
                                appStoreConnectIssuerId
                            )
                        } else {
                            pearzIos.uploadArchiveToTestFlightWithXcodeAccount(
                                env.IOS_EXPORT_OPTIONS_USED ?: ''
                            )
                        }
                    }
                }
            }
        }

        post {
            success {
                script {
                    echo "Unity ${mobilePlatform} build completed: ${env.OUTPUT_FILE_NAME}"
                    if (isWebGL) {
                        echo "Play: ${env.WEB_URL}"
                    } else if (!isIos || !iosBuildToDevice) {
                        echo "Uploaded to Google Drive: ${env.DRIVE_FILE_PATH}"
                    }

                    if (isAndroid && env.AAB_VERSION_CODE?.trim()) {
                        pearzAndroid.saveNextAabVersionCode(env.AAB_VERSION_CODE.toInteger())
                    }

                    if (env.DOWNLOAD_URL?.trim()) {
                        echo "Download URL: ${env.DOWNLOAD_URL}"
                    }
                }
            }

            failure {
                echo "Unity ${mobilePlatform} build failed."
            }

            always {
                // Bắt log chẩn đoán cho build thất bại, khi các stage
                // archive phía trên không kịp chạy. Không archive lại
                // artifact chính vì stage 'Archive Artifact' đã làm.
                // Phải chạy trước khi gửi Telegram để link log có hiệu lực.
                archiveArtifacts(
                    artifacts: isWebGL
                        ? 'Builds/WebGL/build-metadata.json,Builds/WebGL/unity-build.log'
                        : isIos
                        ? 'Builds/iOS/build-metadata.json,Builds/iOS/unity-build.log,Builds/iOS/xcodebuild.log,Builds/iOS/upload.log'
                        : 'Builds/Android/build-metadata.json,Builds/Android/unity-build.log,Builds/Android/upload.log',
                    allowEmptyArchive: true
                )

                // Gửi ở post chứ không phải ở stage: một stage nằm cuối
                // pipeline sẽ bị bỏ qua khi build hỏng, đúng lúc cần báo
                // nhất. Đặt trước bước dọn dẹp vì còn cần đọc metadata.
                script {
                    // Mặc định bật để không thay đổi hành vi các job hiện có.
                    // Đây là cờ tổng cho Telegram và các nền tảng thông báo
                    // khác được bổ sung sau này.
                    def sendNotifications = params.SEND_NOTIFICATIONS == null ||
                        params.SEND_NOTIFICATIONS.toString().toBoolean()
                    def telegramSilent = params.TELEGRAM_SILENT != null &&
                        params.TELEGRAM_SILENT.toString().toBoolean()

                    if (env.PEARZ_SUPERSEDED == 'true') {
                        currentBuild.result = 'NOT_BUILT'
                        currentBuild.description = 'Skipped: a newer push is queued'
                        echo 'Superseded by a newer webhook build; notification skipped.'
                    } else if (!sendNotifications) {
                        echo 'SEND_NOTIFICATIONS is disabled; notification skipped.'
                    } else if (isWebGL) {
                        pearzTelegram.sendWebTelegramNotification(
                            telegramCredentialsId,
                            telegramSilent
                        )
                    } else if (isAndroid) {
                        pearzTelegram.sendTelegramNotification(
                            telegramCredentialsId,
                            telegramSilent
                        )
                    } else {
                        pearzTelegram.sendIosTelegramNotification(
                            telegramCredentialsId,
                            iosBuildToDevice,
                            telegramSilent
                        )
                    }
                }

                script {
                    // Script/template của PearzCI giờ được ghi vào @tmp
                    // (pearzScript.resource). Dòng dưới xoá file tạm của lần
                    // chạy này và các file mà bản PearzCI cũ ghi thẳng vào
                    // workspace.
                    sh(
                        'rm -f telegram-message.txt telegram-caption.txt ' +
                        'web-deploy-result.txt ' +
                        'PearzCI-ExportOptions-Automatic.plist ' +
                        'send-telegram.sh read-build-metadata.sh ' +
                        'remove-applovin-spm.rb levels-pull.mjs ' +
                        'cloudflare-pages-deploy.mjs webgl-index.html ' +
                        'webgl-tool-index.html webtool-worker.mjs ' +
                        '.pearz-ci-ios-device-build'
                    )

                    if (isAndroid) {
                        if (env.PEARZ_ARTIFACT_UPLOADED == 'true') {
                            // Artifact đã được archive, upload Drive xác minh
                            // và Telegram đã gửi/được xử lý. Xoá toàn bộ output
                            // Android để Mac agent không tích APK/AAB nặng.
                            if (fileExists('Builds/Android')) {
                                dir('Builds/Android') {
                                    deleteDir()
                                }
                            }
                            echo 'Removed local Android build output after verified Drive upload.'
                        } else {
                            // Upload hỏng thì giữ output để có thể chẩn đoán
                            // hoặc upload lại; tuyệt đối không xoá bản duy nhất.
                            echo 'Keeping local Android build output because Drive upload was not verified.'
                        }
                    } else if (fileExists('Builds')) {
                        echo 'Cleaning build output...'
                        dir('Builds') {
                            deleteDir()
                        }
                    }
                }
            }
        }
    }
}

// Unity stores the display name in ProjectSettings.asset. Read it before the
// build so the output filename can follow the project without requiring a
// duplicate Jenkins parameter. An explicit PRODUCT_NAME parameter is handled
// by the caller and takes precedence over this value.
def readUnityProductName(String projectPath) {
    def settingsPath = "${projectPath}/ProjectSettings/ProjectSettings.asset"

    if (!fileExists(settingsPath)) {
        return ''
    }

    def settings = readFile(file: settingsPath, encoding: 'UTF-8')
    def productLine = settings.readLines().find { line ->
        line ==~ /^\s*productName\s*:.*/
    }

    if (!productLine) {
        return ''
    }

    def productName = productLine
        .replaceFirst(/^\s*productName\s*:\s*/, '')
        .trim()

    if (productName.size() >= 2) {
        def first = productName[0]
        def last = productName[-1]

        if ((first == '"' && last == '"') ||
            (first == "'" && last == "'")) {
            productName = productName.substring(1, productName.size() - 1)
        }
    }

    return productName.trim()
}

// Đọc giá trị mặc định của GIT_BRANCH khai báo trong Configure, tách biệt
// với giá trị có thể bị override khi bấm Build with Parameters. Trả về ''
// nếu không đọc được, để phía gọi tự lùi về hành vi cũ.
def readConfiguredBranchDefault() {
    try {
        def definitionProperty = currentBuild.rawBuild.parent.getProperty(
            hudson.model.ParametersDefinitionProperty.class
        )
        def definition =
            definitionProperty?.getParameterDefinition('GIT_BRANCH')
        def branch = definition
            ?.getDefaultParameterValue()
            ?.getValue()
            ?.toString()
            ?.trim()

        if (branch) {
            return branch
        }
    } catch (Exception exception) {
        echo(
            'Could not read the GIT_BRANCH job default; the webhook ' +
            'filter falls back to this run\'s value: ' + exception.message
        )
    }

    return ''
}

def readPearzCiVersion() {
    try {
        def version = libraryResource(
            'com/pearz/ci/version.txt'
        )?.trim()

        if (version) {
            return version
        }
    } catch (Exception exception) {
        echo(
            'Could not read the PearzCI version resource: ' +
            exception.message
        )
    }

    return 'unknown'
}

// Gọi ngay trước bước build Unity: build webhook đã có push mới hơn chờ trong
// hàng đợi thì dừng, và khối post không gửi thông báo cho nó.
def stopIfSuperseded() {
    if (isSupersededWebhookBuild()) {
        env.PEARZ_SUPERSEDED = 'true'
        error('A newer webhook build is queued; stopping before the Unity build.')
    }
}

// Build do Generic Webhook Trigger kích hoạt là lỗi thời khi hàng đợi của
// job đang có một build webhook khác: mọi item trong hàng đợi đều mới hơn
// build đang chạy. Build bấm tay không bao giờ bị coi là lỗi thời.
@NonCPS
def isSupersededWebhookBuild() {
    def webhookCause = 'org.jenkinsci.plugins.gwt.GenericCause'
    def build = currentBuild.rawBuild
    if (!build.causes.any { it.class.name == webhookCause }) {
        return false
    }

    return jenkins.model.Jenkins.get().queue.getItems(build.parent).any { item ->
        item.causes.any { it.class.name == webhookCause }
    }
}

// Bước checkout của Jenkins không tải nội dung Git LFS: thiếu bước này các
// file LFS chỉ là file con trỏ ~130 byte, và Unity báo lỗi compile khó hiểu
// (thiếu namespace) vì không nạp được DLL. Chỉ chạy với repository/submodule
// có khai `filter=lfs` trong .gitattributes, nên project không dùng LFS
// không cần cài git-lfs và không đổi hành vi.
def pullGitLfsObjects(String credentialsId) {
    // Smudge bị tắt (`--skip`) để lần `git checkout` kế tiếp của Jenkins
    // không tự tải LFS ngoài ngữ cảnh credential; filter clean vẫn bật để
    // file đã tải không bị Git coi là thay đổi. Mọi lần tải đều đi qua
    // `git lfs pull` bên dưới.
    //
    // Jenkins chạy qua launchd (brew services) không có thư mục Homebrew
    // trong PATH, nên `git lfs` không tìm thấy git-lfs dù máy đã cài. Thêm
    // các thư mục Homebrew vào cuối PATH (không đổi `git` đang dùng), và ghi
    // đường dẫn tuyệt đối của git-lfs vào filter để các lệnh Git ở bước
    // khác (không có PATH này) vẫn chạy được filter.
    def lfsScript = '''
        set -eu
        export PATH="$PATH:/opt/homebrew/bin:/usr/local/bin"
        if [ "$PEARZ_GIT_LFS_MODE" = check ]; then
            git lfs version
            exit 0
        fi
        if [ -n "${PEARZ_GIT_SSH_KEY:-}" ]; then
            export GIT_SSH_COMMAND="ssh -i '$PEARZ_GIT_SSH_KEY' -o IdentitiesOnly=yes -o BatchMode=yes"
        fi
        {
            echo .
            git submodule foreach --quiet --recursive 'echo "$displaypath"'
        } |
        while IFS= read -r repository; do
            if ! git -C "$repository" grep -q -e 'filter=lfs' -- ':(glob)**/.gitattributes'; then
                continue
            fi
            if [ "$PEARZ_GIT_LFS_MODE" = detect ]; then
                echo "$repository"
                continue
            fi
            git_lfs="$(command -v git-lfs)"
            git -C "$repository" config --local filter.lfs.clean "'$git_lfs' clean -- %f"
            git -C "$repository" config --local filter.lfs.smudge "'$git_lfs' smudge --skip -- %f"
            git -C "$repository" config --local filter.lfs.process "'$git_lfs' filter-process --skip"
            git -C "$repository" config --local filter.lfs.required true
            git -C "$repository" lfs pull < /dev/null
        done
    '''

    def lfsRepositories = withEnv(['PEARZ_GIT_LFS_MODE=detect']) {
        sh(script: lfsScript, returnStdout: true).trim()
    }
    if (!lfsRepositories) {
        return
    }

    def lfsCheckStatus = withEnv(['PEARZ_GIT_LFS_MODE=check']) {
        sh(script: lfsScript, returnStatus: true)
    }
    if (lfsCheckStatus != 0) {
        error(
            'This repository uses Git LFS, but git-lfs is not available ' +
            'on the Jenkins agent. Install it (brew install git-lfs). ' +
            'PearzCI looks in the Jenkins PATH, /opt/homebrew/bin and ' +
            '/usr/local/bin.'
        )
    }

    // GIT_TERMINAL_PROMPT=0 và timeout để bước này fail thay vì treo chờ
    // đăng nhập khi xác thực hỏng.
    def pull = {
        withEnv(['PEARZ_GIT_LFS_MODE=pull', 'GIT_TERMINAL_PROMPT=0']) {
            timeout(time: 30, unit: 'MINUTES') {
                sh lfsScript
            }
        }
    }

    if (!credentialsId) {
        pull()
        return
    }

    withCredentials([
        sshUserPrivateKey(
            credentialsId: credentialsId,
            keyFileVariable: 'PEARZ_GIT_SSH_KEY'
        )
    ]) {
        pull()
    }
}

def normalizeGitBranch(Object branchValue) {
    def branch = branchValue?.toString()?.trim() ?: 'master'
    branch = branch.replaceFirst(/^refs\/heads\//, '')
    branch = branch.replaceFirst(/^origin\//, '')
    branch = branch.replaceFirst(/^\*\//, '')
    return branch
}

def extractGitHubRepository(String repositoryUrl) {
    def repository = repositoryUrl?.trim() ?: ''
    repository = repository.replaceFirst(/^ssh:\/\/[^\/]+\//, '')
    repository = repository.replaceFirst(/^https?:\/\/[^\/]+\//, '')
    repository = repository.replaceFirst(/^git@[^:]+:/, '')
    repository = repository.replaceFirst(/\.git$/, '')
    return repository.replaceAll(/^\/+|\/+$/, '')
}

def regexEscape(String value) {
    def specialCharacters = '\\.^$|()[]{}*+?'
    return value.collect { character ->
        specialCharacters.indexOf(character as String) >= 0
            ? "\\${character}"
            : character
    }.join('')
}
