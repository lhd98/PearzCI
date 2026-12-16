#if UNITY_EDITOR

using System;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEngine;

namespace Pearz.CI
{
public static class BuildEntry
{
    private const string LogPrefix = "[Pearz.CI]";
    private const string IosDeviceBuildMarkerFileName = ".pearz-ci-ios-device-build";
    private const string ReleaseDefineSymbol = "RELEASE";

    /// <summary>
    /// Jenkins entry point:
    /// -executeMethod Pearz.CI.BuildEntry.BuildAndroid
    /// </summary>
    public static void BuildAndroid()
    {
        // Giữ ngoài try để khối catch còn ghi được metadata thất bại,
        // kể cả khi lỗi xảy ra trước lúc Unity bắt đầu build.
        BuildConfiguration configuration = null;
        BuildReport         report        = null;

        try
        {
            Log("========================================");
            Log("Starting Android build");
            Log($"Unity version: {Application.unityVersion}");
            Log($"Project path: {GetProjectPath()}");
            Log("========================================");

            string[] scenes = GetEnabledScenes();

            if (scenes.Length == 0)
            {
                throw new InvalidOperationException(
                    "Không có scene nào được bật trong Build Profiles / Build Settings.");
            }

            foreach (string scene in scenes)
            {
                Log($"Scene: {scene}");
            }

            configuration = ReadConfiguration();

            PrintConfiguration(configuration);
            PrepareOutputDirectory(configuration.OutputPath);
            ApplyAndroidSettings(configuration);
            CleanAddressablesIfRequested();
            BuildGameContentPacks();
            ConfigureKeystore(configuration);

            // APK giữ versionName cố định = PlayerSettings.bundleVersion để
            // Gradle configuration cache không bị đổi theo từng Jenkins build.
            // AAB cũng dùng đúng APP_VERSION làm versionName (ví dụ "1.0.2");
            // Google Play chỉ yêu cầu versionCode khác nhau.
            //
            // Ngoài ra, chèn "1.0.0-<build>" vào APK dưới dạng asset
            // pearz-build-info.txt (nằm trong StreamingAssets). Chỉ đụng vào
            // sau khi Bee sinh Gradle project, nên không invalid configuration
            // cache; game runtime có thể đọc để hiển thị build tester đang
            // dùng. Chỉ ghi khi nội dung thay đổi, để `mergeReleaseAssets`
            // được UP-TO-DATE giữa các build cùng build number.
            AndroidBuildInfoPostProcessor.SetBuildInfo(configuration.AppVersion);
            AndroidBuildInfoPostProcessor.SetAndroidVersionNames(
                configuration.ProjectBundleVersion,
                null);

            BuildPlayerOptions buildPlayerOptions = new BuildPlayerOptions
            {
                scenes           = scenes,
                locationPathName = configuration.OutputPath,
                target           = BuildTarget.Android,
                targetGroup      = BuildTargetGroup.Android,
                options          = GetAndroidCompressionBuildOptions(
                    configuration.BuildAppBundle,
                    configuration.DevelopmentBuild),
                extraScriptingDefines = GetAndroidExtraScriptingDefines(configuration)
            };

            Log(
                "Extra scripting defines for this build: " +
                (buildPlayerOptions.extraScriptingDefines.Length > 0
                    ? string.Join(";", buildPlayerOptions.extraScriptingDefines)
                    : "<none>"));

            Log("Calling BuildPipeline.BuildPlayer...");

            try
            {
                report = BuildPipeline.BuildPlayer(buildPlayerOptions);
            }
            finally
            {
                try
                {
                    // Gradle đã dùng AAB versionName ở thời điểm này. Trả
                    // generated project về base version trước khi Jenkins
                    // chạy build APK tiếp theo để cache không bị kế thừa.
                    AndroidBuildInfoPostProcessor.RestoreBaseVersionName();
                }
                finally
                {
                    AndroidBuildInfoPostProcessor.ClearBuildInfo();
                    AndroidBuildInfoPostProcessor.ClearAndroidVersionNames();
                }
            }
            BuildSummary summary = report.summary;

            PrintBuildSummary(summary);

            if (summary.result != BuildResult.Succeeded)
            {
                throw new Exception(
                    $"Android build failed. Result: {summary.result}, " +
                    $"Errors: {summary.totalErrors}");
            }

            if (!File.Exists(configuration.OutputPath))
            {
                throw new FileNotFoundException(
                    "Unity báo build thành công nhưng không tìm thấy output.",
                    configuration.OutputPath);
            }

            TryWriteBuildMetadata(report, configuration, string.Empty);

            Log("========================================");
            Log("ANDROID BUILD SUCCEEDED");
            Log($"Output: {configuration.OutputPath}");
            Log($"Size: {FormatBytes(new FileInfo(configuration.OutputPath).Length)}");
            Log("========================================");

            ExitBatchMode(0);
        }
        catch (Exception exception)
        {
            Debug.LogException(exception);
            Error("========================================");
            Error("ANDROID BUILD FAILED");
            Error(exception.Message);
            Error("========================================");

            // Phải ghi trước EditorApplication.Exit: lệnh này kết thúc
            // tiến trình ngay, nên finally không chắc chạy. Không có file
            // này thì Jenkins không biết lý do build hỏng.
            TryWriteBuildMetadata(report, configuration, exception.Message);

            if (Application.isBatchMode)
            {
                EditorApplication.Exit(1);
                return;
            }

            throw;
        }
    }

    /// <summary>
    /// Jenkins entry point for a macOS agent:
    /// -executeMethod Pearz.CI.BuildEntry.BuildIOS
    /// Exports an Xcode project; Jenkins signs and packages the IPA with Xcode.
    /// </summary>
    public static void BuildIOS()
    {
        IosBuildConfiguration configuration = null;
        BuildReport report = null;

        try
        {
            Log("Starting iOS Xcode project export");
            string[] scenes = GetEnabledScenes();

            if (scenes.Length == 0)
                throw new InvalidOperationException(
                    "Không có scene nào được bật trong Build Profiles / Build Settings.");

            configuration = ReadIosConfiguration();
            PrepareOutputFolder(configuration.OutputPath);
            ApplyIosSettings(configuration);
            CleanAddressablesIfRequested();
            BuildGameContentPacks();

            string[] extraDefines = GetIosExtraScriptingDefines(configuration);
            Log(
                "Extra scripting defines for this build: " +
                (extraDefines.Length > 0 ? string.Join(";", extraDefines) : "<none>"));

            report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
            {
                scenes = scenes,
                locationPathName = configuration.OutputPath,
                target = BuildTarget.iOS,
                targetGroup = BuildTargetGroup.iOS,
                options = BuildOptions.None,
                extraScriptingDefines = extraDefines
            });

            PrintBuildSummary(report.summary);

            if (report.summary.result != BuildResult.Succeeded ||
                !Directory.Exists(configuration.OutputPath))
            {
                throw new Exception(
                    $"iOS Xcode export failed. Result: {report.summary.result}, " +
                    $"Errors: {report.summary.totalErrors}");
            }

            RemoveIapCapabilityForPersonalTeamDeviceBuild(configuration.OutputPath);
            // StreamingAssets của iOS nằm ở Data/Raw; thư mục Data được Xcode
            // project tham chiếu cả thư mục nên file thêm vào được đóng gói.
            WriteBuildInfoFile(
                Path.Combine(configuration.OutputPath, "Data", "Raw"),
                configuration.CiVersion);
            TryWriteIosBuildMetadata(report, configuration, string.Empty);
            Log("IOS XCODE EXPORT SUCCEEDED");
            Log($"Output: {configuration.OutputPath}");
            ExitBatchMode(0);
        }
        catch (Exception exception)
        {
            Debug.LogException(exception);
            Error("IOS XCODE EXPORT FAILED");
            Error(exception.Message);
            // Ghi trước EditorApplication.Exit để Jenkins báo được lý do.
            TryWriteIosBuildMetadata(report, configuration, exception.Message);
            if (Application.isBatchMode)
            {
                EditorApplication.Exit(1);
                return;
            }
            throw;
        }
    }

    /// <summary>
    /// Jenkins entry point for a WebGL player:
    /// -executeMethod Pearz.CI.BuildEntry.BuildWebGL
    /// OUTPUT_PATH là thư mục site (index.html + Build/); Jenkins deploy
    /// nguyên thư mục này lên Cloudflare Pages.
    /// </summary>
    public static void BuildWebGL()
    {
        WebGLBuildConfiguration configuration = null;
        BuildReport report = null;

        try
        {
            Log("Starting WebGL build");
            string[] scenes = GetEnabledScenes();
            if (scenes.Length == 0)
                throw new InvalidOperationException(
                    "Không có scene nào được bật trong Build Profiles / Build Settings.");

            configuration = ReadWebGLConfiguration();
            PrepareOutputFolder(configuration.OutputPath);
            ApplyWebGLSettings(configuration);

            report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
            {
                scenes = scenes,
                locationPathName = configuration.OutputPath,
                target = BuildTarget.WebGL,
                targetGroup = BuildTargetGroup.WebGL,
                options = configuration.DevelopmentBuild
                    ? BuildOptions.Development
                    : BuildOptions.None
            });

            PrintBuildSummary(report.summary);
            if (report.summary.result != BuildResult.Succeeded ||
                !Directory.Exists(Path.Combine(configuration.OutputPath, "Build")))
            {
                throw new Exception(
                    $"WebGL build failed. Result: {report.summary.result}, " +
                    $"Errors: {report.summary.totalErrors}");
            }

            WriteBuildInfoFile(
                Path.Combine(configuration.OutputPath, "StreamingAssets"),
                configuration.CiVersion);
            TryWriteWebGLBuildMetadata(report, configuration, string.Empty);
            Log("WEBGL BUILD SUCCEEDED");
            Log($"Output: {configuration.OutputPath}");
            ExitBatchMode(0);
        }
        catch (Exception exception)
        {
            Debug.LogException(exception);
            Error("WEBGL BUILD FAILED");
            Error(exception.Message);
            TryWriteWebGLBuildMetadata(report, configuration, exception.Message);
            if (Application.isBatchMode)
            {
                EditorApplication.Exit(1);
                return;
            }
            throw;
        }
    }

    /// <summary>
    /// CLEAN_ADDRESSABLES=true: bỏ cache Addressables/SBP để bundle được build
    /// lại từ đầu (ví dụ đổi nội dung PNG mà giữ GUID). Tắt thì không làm gì.
    /// Gọi bằng reflection vì không phải game nào cũng có Addressables.
    /// </summary>
    private static void CleanAddressablesIfRequested()
    {
        const string tag = "[CleanAddressables]";
        if (!GetBooleanEnvironmentVariable("CLEAN_ADDRESSABLES", false))
            return;

        Log($"{tag} CLEAN_ADDRESSABLES is enabled.");

        Type settingsType = FindType(
            "UnityEditor.AddressableAssets.Settings.AddressableAssetSettings");
        if (settingsType == null)
        {
            Log($"{tag} Addressables package not found; skipping clean.");
            return;
        }

        var cleanMethod = settingsType.GetMethod(
            "CleanPlayerContent",
            System.Reflection.BindingFlags.Public | System.Reflection.BindingFlags.Static,
            null,
            new[] { FindType("UnityEditor.AddressableAssets.Build.IDataBuilder") },
            null);
        if (cleanMethod == null)
            throw new MissingMethodException(settingsType.FullName, "CleanPlayerContent");
        Log($"{tag} AddressableAssetSettings.CleanPlayerContent(null)");
        cleanMethod.Invoke(null, new object[] { null });

        Type buildCacheType = FindType("UnityEditor.Build.Pipeline.Utilities.BuildCache");
        var purgeMethod = buildCacheType?.GetMethod(
            "PurgeCache",
            System.Reflection.BindingFlags.Public | System.Reflection.BindingFlags.Static,
            null,
            new[] { typeof(bool) },
            null);
        if (purgeMethod == null)
        {
            Log($"{tag} Scriptable Build Pipeline BuildCache.PurgeCache(bool) not found; skipping.");
        }
        else
        {
            Log($"{tag} BuildCache.PurgeCache(false)");
            purgeMethod.Invoke(null, new object[] { false });
        }

        string addressablesLibrary = Path.Combine(
            GetProjectPath(), "Library", "com.unity.addressables");
        if (Directory.Exists(addressablesLibrary))
        {
            Log($"{tag} Deleting {addressablesLibrary}");
            Directory.Delete(addressablesLibrary, true);
        }
        else
        {
            Log($"{tag} {addressablesLibrary} does not exist; nothing to delete.");
        }

        Log($"{tag} Done.");
    }

    private static Type FindType(string fullName)
    {
        return AppDomain.CurrentDomain.GetAssemblies()
            .Select(assembly => assembly.GetType(fullName))
            .FirstOrDefault(found => found != null);
    }

    /// <summary>
    /// Hook tuỳ chọn của game: build các pack nội dung Addressables cho target
    /// đang chọn, trước khi build player. Gọi bằng reflection vì type chỉ có ở
    /// một số game. Không gọi PictureContentCi.BuildPacks: trong batchmode nó
    /// thoát Unity luôn.
    /// </summary>
    private static void BuildGameContentPacks()
    {
        const string typeName = "Game.Editor.Pictures.PicturePackBuilder";
        const string methodName = "TryBuildAllPacks";

        Type type = AppDomain.CurrentDomain.GetAssemblies()
            .Select(assembly => assembly.GetType(typeName))
            .FirstOrDefault(found => found != null);
        if (type == null)
            return;

        var method = type.GetMethod(methodName, Type.EmptyTypes);
        if (method == null || !method.IsStatic || method.ReturnType != typeof(bool))
            throw new MissingMethodException(
                $"{typeName} phải có public static bool {methodName}().");

        Log($"Building content packs: {typeName}.{methodName}");
        if (!(bool)method.Invoke(null, null))
            throw new Exception("Build content pack thất bại, xem log phía trên.");
    }

    /// <summary>
    /// Unity IAP adds the In-App Purchase Xcode capability during export.
    /// Apple Personal Team profiles cannot sign that capability. For the
    /// Jenkins device-test path only, remove it after the Unity export.
    /// </summary>
    private static void RemoveIapCapabilityForPersonalTeamDeviceBuild(string outputPath)
    {
        string markerPath = Path.Combine(GetProjectPath(), IosDeviceBuildMarkerFileName);
        if (!File.Exists(markerPath))
            return;

        // Tương đương PBXProject.GetPBXProjectPath, nhưng không cần
        // UnityEditor.iOS.Xcode: assembly đó chỉ có khi máy cài iOS Build
        // Support, thiếu nó thì package không compile được trên máy chỉ build
        // Android/WebGL.
        string projectPath = Path.Combine(
            outputPath, "Unity-iPhone.xcodeproj", "project.pbxproj");
        if (!File.Exists(projectPath))
            throw new FileNotFoundException("Exported Xcode project file was not found.", projectPath);

        const string capabilityPattern =
            @"\s*com\.apple\.InAppPurchase\s*=\s*\{\s*enabled\s*=\s*1;\s*\};";
        string contents = File.ReadAllText(projectPath);
        string updatedContents = Regex.Replace(contents, capabilityPattern, string.Empty);

        if (contents == updatedContents)
        {
            Log("iOS device export: In-App Purchase capability was not present in the Xcode project.");
            return;
        }

        File.WriteAllText(projectPath, updatedContents);
        Log("iOS device export: removed In-App Purchase capability for Personal Team signing.");
    }

    private static BuildConfiguration ReadConfiguration()
    {
        string projectPath = GetProjectPath();

        string defaultOutputPath = Path.Combine(
            projectPath,
            "Builds",
            "Android",
            "app.apk");

        string outputPath = Path.GetFullPath(
            GetEnvironmentVariable("OUTPUT_PATH", defaultOutputPath));

        bool buildAppBundle = GetBooleanEnvironmentVariable(
            "BUILD_APP_BUNDLE",
            false);
        bool developmentBuild = GetBooleanEnvironmentVariable(
            "DEVELOPMENT_BUILD",
            false);

        outputPath = Path.ChangeExtension(
            outputPath,
            buildAppBundle ? ".aab" : ".apk");

        return new BuildConfiguration
        {
            OutputPath        = outputPath,
            BuildAppBundle = buildAppBundle,
            DevelopmentBuild = developmentBuild,
            AndroidCreateSymbols =
                GetEnvironmentVariable("ANDROID_CREATE_SYMBOLS"),

            Il2CppCodeGeneration =
                GetEnvironmentVariable("IL2CPP_CODE_GENERATION"),
            ManagedStrippingLevel =
                GetEnvironmentVariable("MANAGED_STRIPPING_LEVEL"),
            StripEngineCode =
                GetNullableBooleanEnvironmentVariable("STRIP_ENGINE_CODE"),
            MinifyRelease =
                GetNullableBooleanEnvironmentVariable("MINIFY_RELEASE"),

            ProductName      = GetEnvironmentVariable("PRODUCT_NAME"),
            BundleIdentifier = GetEnvironmentVariable("BUNDLE_IDENTIFIER"),
            ScriptingDefineSymbols =
                GetEnvironmentVariable("SCRIPTING_DEFINE_SYMBOLS"),

            ProjectBundleVersion = GetEnvironmentVariable(
                "APP_VERSION",
                PlayerSettings.bundleVersion),
            AppVersion = BuildCiVersion(
                GetEnvironmentVariable("APP_VERSION", PlayerSettings.bundleVersion),
                GetEnvironmentVariable("CI_BUILD_NUMBER")),

            AndroidVersionCode = GetIntegerEnvironmentVariable(
                "ANDROID_VERSION_CODE",
                PlayerSettings.Android.bundleVersionCode),

            KeystorePath     = GetEnvironmentVariable("KEYSTORE_PATH"),
            KeystorePassword = GetEnvironmentVariable("KEYSTORE_PASSWORD"),
            KeyAliasName     = GetEnvironmentVariable("KEY_ALIAS_NAME"),
            KeyAliasPassword = GetEnvironmentVariable("KEY_ALIAS_PASSWORD")
        };
    }

    private static IosBuildConfiguration ReadIosConfiguration()
    {
        string outputPath = Path.GetFullPath(GetEnvironmentVariable(
            "OUTPUT_PATH",
            Path.Combine(GetProjectPath(), "Builds", "iOS", "Unity-iPhone")));

        return new IosBuildConfiguration
        {
            OutputPath = outputPath,
            ProductName = GetEnvironmentVariable("PRODUCT_NAME"),
            BundleIdentifier = GetEnvironmentVariable("BUNDLE_IDENTIFIER"),
            ScriptingDefineSymbols = GetEnvironmentVariable("SCRIPTING_DEFINE_SYMBOLS"),
            AppVersion = GetEnvironmentVariable("APP_VERSION", PlayerSettings.bundleVersion),
            BuildNumber = GetEnvironmentVariable(
                "IOS_BUILD_NUMBER", PlayerSettings.iOS.buildNumber),
            CiVersion = BuildCiVersion(
                GetEnvironmentVariable("APP_VERSION", PlayerSettings.bundleVersion),
                GetEnvironmentVariable("CI_BUILD_NUMBER")),
            // Jenkins đặt true cho IPA xuất theo method app-store.
            StoreBuild = GetBooleanEnvironmentVariable("PEARZ_STORE_BUILD", false),
            Il2CppCodeGeneration = GetEnvironmentVariable("IL2CPP_CODE_GENERATION"),
            ManagedStrippingLevel = GetEnvironmentVariable("MANAGED_STRIPPING_LEVEL"),
            StripEngineCode = GetNullableBooleanEnvironmentVariable("STRIP_ENGINE_CODE")
        };
    }

    private static WebGLBuildConfiguration ReadWebGLConfiguration()
    {
        string outputPath = Path.GetFullPath(GetEnvironmentVariable(
            "OUTPUT_PATH",
            Path.Combine(GetProjectPath(), "Builds", "WebGL", "site")));

        return new WebGLBuildConfiguration
        {
            OutputPath = outputPath,
            DevelopmentBuild = GetBooleanEnvironmentVariable("DEVELOPMENT_BUILD", false),
            ProductName = GetEnvironmentVariable("PRODUCT_NAME"),
            ScriptingDefineSymbols = GetEnvironmentVariable("SCRIPTING_DEFINE_SYMBOLS"),
            AppVersion = GetEnvironmentVariable("APP_VERSION", PlayerSettings.bundleVersion),
            CiVersion = BuildCiVersion(
                GetEnvironmentVariable("APP_VERSION", PlayerSettings.bundleVersion),
                GetEnvironmentVariable("CI_BUILD_NUMBER")),
            Il2CppCodeGeneration = GetEnvironmentVariable("IL2CPP_CODE_GENERATION"),
            ManagedStrippingLevel = GetEnvironmentVariable("MANAGED_STRIPPING_LEVEL"),
            StripEngineCode = GetNullableBooleanEnvironmentVariable("STRIP_ENGINE_CODE")
        };
    }

    private static void ApplyWebGLSettings(WebGLBuildConfiguration configuration)
    {
        if (EditorUserBuildSettings.activeBuildTarget != BuildTarget.WebGL &&
            !EditorUserBuildSettings.SwitchActiveBuildTarget(
                BuildTargetGroup.WebGL, BuildTarget.WebGL))
            throw new Exception(
                "Không thể chuyển active build target sang WebGL. " +
                "Kiểm tra Unity trên agent đã cài WebGL Build Support.");

        if (!string.IsNullOrWhiteSpace(configuration.ProductName))
            PlayerSettings.productName = configuration.ProductName;
        if (!string.IsNullOrWhiteSpace(configuration.ScriptingDefineSymbols))
            SetWebGLScriptingDefineSymbols(configuration.ScriptingDefineSymbols);
        if (!string.IsNullOrWhiteSpace(configuration.AppVersion))
            PlayerSettings.bundleVersion = configuration.AppVersion;
        if (!string.IsNullOrWhiteSpace(configuration.Il2CppCodeGeneration))
            PlayerSettings.SetIl2CppCodeGeneration(NamedBuildTarget.WebGL,
                ParseIl2CppCodeGeneration(configuration.Il2CppCodeGeneration));
        if (!string.IsNullOrWhiteSpace(configuration.ManagedStrippingLevel))
            PlayerSettings.SetManagedStrippingLevel(NamedBuildTarget.WebGL,
                ParseManagedStrippingLevel(configuration.ManagedStrippingLevel));
        if (configuration.StripEngineCode.HasValue)
            PlayerSettings.stripEngineCode = configuration.StripEngineCode.Value;

        // Gzip + decompression fallback: loader tự giải nén bằng JS nên
        // Cloudflare Pages không cần header Content-Encoding riêng. Tên file
        // cố định (không hash) để Jenkins sinh index.html từ thư mục Build/.
        PlayerSettings.WebGL.compressionFormat = WebGLCompressionFormat.Gzip;
        PlayerSettings.WebGL.decompressionFallback = true;
        PlayerSettings.WebGL.nameFilesAsHashes = false;
        PlayerSettings.WebGL.dataCaching = true;
    }

    // iOS (thư mục Xcode project) và WebGL (thư mục site): output là cả một
    // thư mục, xoá sạch rồi tạo lại để không lẫn file của lần build trước.
    private static void PrepareOutputFolder(string outputPath)
    {
        if (Directory.Exists(outputPath))
            FileUtil.DeleteFileOrDirectory(outputPath);
        Directory.CreateDirectory(outputPath);
    }

    private static void ApplyIosSettings(IosBuildConfiguration configuration)
    {
        if (EditorUserBuildSettings.activeBuildTarget != BuildTarget.iOS &&
            !EditorUserBuildSettings.SwitchActiveBuildTarget(
                BuildTargetGroup.iOS, BuildTarget.iOS))
        {
            throw new Exception("Không thể chuyển active build target sang iOS.");
        }
        if (!string.IsNullOrWhiteSpace(configuration.ProductName))
            PlayerSettings.productName = configuration.ProductName;
        if (!string.IsNullOrWhiteSpace(configuration.BundleIdentifier))
            SetIosApplicationIdentifier(configuration.BundleIdentifier);
        if (!string.IsNullOrWhiteSpace(configuration.ScriptingDefineSymbols))
            SetIosScriptingDefineSymbols(configuration.ScriptingDefineSymbols);
        if (!string.IsNullOrWhiteSpace(configuration.AppVersion))
            PlayerSettings.bundleVersion = configuration.AppVersion;
        if (!string.IsNullOrWhiteSpace(configuration.BuildNumber))
            PlayerSettings.iOS.buildNumber = configuration.BuildNumber;
        if (!string.IsNullOrWhiteSpace(configuration.Il2CppCodeGeneration))
            PlayerSettings.SetIl2CppCodeGeneration(NamedBuildTarget.iOS,
                ParseIl2CppCodeGeneration(configuration.Il2CppCodeGeneration));
        if (!string.IsNullOrWhiteSpace(configuration.ManagedStrippingLevel))
            PlayerSettings.SetManagedStrippingLevel(NamedBuildTarget.iOS,
                ParseManagedStrippingLevel(configuration.ManagedStrippingLevel));
        if (configuration.StripEngineCode.HasValue)
            PlayerSettings.stripEngineCode = configuration.StripEngineCode.Value;
    }

    private static void ApplyAndroidSettings(BuildConfiguration configuration)
    {
        Log("Applying Android build settings...");

        if (EditorUserBuildSettings.activeBuildTarget != BuildTarget.Android)
        {
            Log("Switching active build target to Android...");

            bool switched = EditorUserBuildSettings.SwitchActiveBuildTarget(
                BuildTargetGroup.Android,
                BuildTarget.Android);

            if (!switched)
            {
                throw new Exception(
                    "Không thể chuyển active build target sang Android.");
            }
        }

        EditorUserBuildSettings.buildAppBundle =
            configuration.BuildAppBundle;

        ApplyAndroidCreateSymbols(configuration);

        ApplySizeOptimizationSettings(configuration);

        // Giữ Project Settings hiện tại nếu Jenkins không truyền giá trị.
        if (!string.IsNullOrWhiteSpace(configuration.ProductName))
        {
            PlayerSettings.productName = configuration.ProductName;
        }

        if (!string.IsNullOrWhiteSpace(configuration.BundleIdentifier))
        {
            SetAndroidApplicationIdentifier(
                configuration.BundleIdentifier);
        }

        if (!string.IsNullOrWhiteSpace(
                configuration.ScriptingDefineSymbols))
        {
            SetAndroidScriptingDefineSymbols(
                configuration.ScriptingDefineSymbols);
        }

        if (!string.IsNullOrWhiteSpace(configuration.ProjectBundleVersion))
        {
            PlayerSettings.bundleVersion = configuration.ProjectBundleVersion;
        }

        if (configuration.AndroidVersionCode <= 0)
        {
            throw new ArgumentOutOfRangeException(
                nameof(configuration.AndroidVersionCode),
                "ANDROID_VERSION_CODE phải lớn hơn 0.");
        }

        PlayerSettings.Android.bundleVersionCode =
            configuration.AndroidVersionCode;

        Log($"Product name: {PlayerSettings.productName}");
        Log($"Application identifier: {GetAndroidApplicationIdentifier()}");
        Log($"Bundle version: {PlayerSettings.bundleVersion}");
        Log($"Android package version name: {configuration.AppVersion}");
        Log($"Android version code: {PlayerSettings.Android.bundleVersionCode}");
        Log($"Build App Bundle: {EditorUserBuildSettings.buildAppBundle}");
        Log($"Android create symbols: {EditorUserBuildSettings.androidCreateSymbols}");
        Log($"Target architectures: {PlayerSettings.Android.targetArchitectures}");

        Log(
            "IL2CPP code generation: " +
            PlayerSettings.GetIl2CppCodeGeneration(NamedBuildTarget.Android));

        Log(
            "Managed stripping level: " +
            PlayerSettings.GetManagedStrippingLevel(NamedBuildTarget.Android));

        Log($"Strip engine code: {PlayerSettings.stripEngineCode}");
        Log($"Minify release: {PlayerSettings.Android.minifyRelease}");
        Log($"Scripting define symbols: {GetAndroidScriptingDefineSymbols()}");
    }

    // androidCreateSymbols nằm trong EditorUserBuildSettings (Library/, riêng
    // từng máy) nên không đi theo repo game. Bản store (AAB, không Development)
    // mặc định Public để Unity sinh *.symbols.zip cạnh AAB, giải được stack
    // native (libil2cpp/libunity) của Crashlytics/Play. ANDROID_CREATE_SYMBOLS
    // (Disabled|None|Public|Debugging) ghi đè; APK/Development build không
    // truyền thì Disabled (không kế thừa Public từ lần build AAB trước).
    private static void ApplyAndroidCreateSymbols(BuildConfiguration configuration)
    {
        string requested = configuration.AndroidCreateSymbols?.Trim();
        bool storeBuild =
            configuration.BuildAppBundle && !configuration.DevelopmentBuild;

        if (string.IsNullOrEmpty(requested))
        {
            // Đặt tường minh cả hai nhánh: giá trị lưu trong Library/ nên
            // một lần build AAB (Public) sẽ dính sang các bản APK sau.
            EditorUserBuildSettings.androidCreateSymbols = storeBuild
                ? AndroidCreateSymbols.Public
                : AndroidCreateSymbols.Disabled;
            return;
        }

        if (string.Equals(requested, "None", StringComparison.OrdinalIgnoreCase))
        {
            requested = nameof(AndroidCreateSymbols.Disabled);
        }

        if (!Enum.TryParse(requested, true, out AndroidCreateSymbols value) ||
            !Enum.IsDefined(typeof(AndroidCreateSymbols), value))
        {
            throw new ArgumentException(
                "ANDROID_CREATE_SYMBOLS phải là Disabled, None, Public " +
                $"hoặc Debugging (nhận được: '{requested}').");
        }

        EditorUserBuildSettings.androidCreateSymbols = value;
    }

    private static void ApplySizeOptimizationSettings(
        BuildConfiguration configuration)
    {
        // Luôn build cả ARMv7 lẫn ARM64. TARGET_ARCHITECTURES từng cho chọn
        // ARM64-only, nhưng thực tế mọi build đều cần cả hai để phủ máy cũ,
        // nên bỏ tham số và ép cứng ở đây.
        PlayerSettings.Android.targetArchitectures =
            AndroidArchitecture.ARMv7 | AndroidArchitecture.ARM64;

        if (!string.IsNullOrWhiteSpace(configuration.Il2CppCodeGeneration))
        {
            PlayerSettings.SetIl2CppCodeGeneration(
                NamedBuildTarget.Android,
                ParseIl2CppCodeGeneration(
                    configuration.Il2CppCodeGeneration));
        }

        if (!string.IsNullOrWhiteSpace(configuration.ManagedStrippingLevel))
        {
            PlayerSettings.SetManagedStrippingLevel(
                NamedBuildTarget.Android,
                ParseManagedStrippingLevel(
                    configuration.ManagedStrippingLevel));
        }

        if (configuration.StripEngineCode.HasValue)
        {
            PlayerSettings.stripEngineCode =
                configuration.StripEngineCode.Value;
        }

        if (configuration.MinifyRelease.HasValue)
        {
            PlayerSettings.Android.minifyRelease =
                configuration.MinifyRelease.Value;
        }
    }

    private static Il2CppCodeGeneration ParseIl2CppCodeGeneration(
        string value)
    {
        switch (NormalizeChoice(value))
        {
            case "OPTIMIZESIZE":
            case "SIZE":
                return Il2CppCodeGeneration.OptimizeSize;

            case "OPTIMIZESPEED":
            case "SPEED":
                return Il2CppCodeGeneration.OptimizeSpeed;

            default:
                throw new ArgumentException(
                    $"IL2CPP_CODE_GENERATION không hợp lệ: '{value}'. " +
                    "Giá trị hợp lệ: OptimizeSize hoặc OptimizeSpeed.");
        }
    }

    private static ManagedStrippingLevel ParseManagedStrippingLevel(
        string value)
    {
        switch (NormalizeChoice(value))
        {
            case "LOW":
                return ManagedStrippingLevel.Low;

            case "MEDIUM":
                return ManagedStrippingLevel.Medium;

            case "HIGH":
                return ManagedStrippingLevel.High;

            default:
                throw new ArgumentException(
                    $"MANAGED_STRIPPING_LEVEL không hợp lệ: '{value}'. " +
                    "Giá trị hợp lệ: Low, Medium hoặc High.");
        }
    }

    private static string NormalizeChoice(string value)
    {
        return new string(
            value
                .Where(char.IsLetterOrDigit)
                .Select(char.ToUpperInvariant)
                .ToArray());
    }

    private static void ConfigureKeystore(
        BuildConfiguration configuration)
    {
        bool hasAnyKeystoreValue =
            !string.IsNullOrWhiteSpace(configuration.KeystorePath) ||
            !string.IsNullOrWhiteSpace(configuration.KeystorePassword) ||
            !string.IsNullOrWhiteSpace(configuration.KeyAliasName) ||
            !string.IsNullOrWhiteSpace(configuration.KeyAliasPassword);

        if (!hasAnyKeystoreValue)
        {
            Log("No keystore environment variables provided.");
            Log("Using current Player Settings signing configuration.");

            return;
        }

        bool hasExplicitKeystorePath =
            !string.IsNullOrWhiteSpace(configuration.KeystorePath);
        string configuredKeystorePath = configuration.KeystorePath;

        if (string.IsNullOrWhiteSpace(configuredKeystorePath))
        {
            string bundleIdentifier = GetAndroidApplicationIdentifier();

            if (string.IsNullOrWhiteSpace(bundleIdentifier))
            {
                throw new Exception(
                    "Không thể xác định Android package name để tìm keystore.");
            }

            configuredKeystorePath = Path.Combine(
                GetProjectPath(),
                "Config",
                bundleIdentifier + ".keystore");

            Log(
                "KEYSTORE_PATH not provided. " +
                "Using the project keystore convention.");
        }
        else if (!Path.IsPathRooted(configuredKeystorePath))
        {
            configuredKeystorePath = Path.Combine(
                GetProjectPath(),
                configuredKeystorePath);
        }

        string keystorePath = Path.GetFullPath(configuredKeystorePath);

        if (!File.Exists(keystorePath))
        {
            if (!hasExplicitKeystorePath)
            {
                Log(
                    "No project keystore found at the convention path. " +
                    "Using Unity's default signing configuration.");

                return;
            }

            throw new FileNotFoundException(
                "Không tìm thấy Android keystore.",
                keystorePath);
        }

        if (string.IsNullOrWhiteSpace(configuration.KeystorePassword))
            throw new Exception("Thiếu biến KEYSTORE_PASSWORD.");

        if (string.IsNullOrWhiteSpace(configuration.KeyAliasName))
            throw new Exception("Thiếu biến KEY_ALIAS_NAME.");

        if (string.IsNullOrWhiteSpace(configuration.KeyAliasPassword))
            throw new Exception("Thiếu biến KEY_ALIAS_PASSWORD.");

        PlayerSettings.Android.useCustomKeystore = true;
        PlayerSettings.Android.keystoreName      = keystorePath;

        PlayerSettings.Android.keystorePass =
            configuration.KeystorePassword;

        PlayerSettings.Android.keyaliasName =
            configuration.KeyAliasName;

        PlayerSettings.Android.keyaliasPass =
            configuration.KeyAliasPassword;

        Log($"Keystore path: {PlayerSettings.Android.keystoreName}");
        Log($"Key alias: {PlayerSettings.Android.keyaliasName}");
    }

    private static string[] GetEnabledScenes()
    {
        return EditorBuildSettings.scenes
            .Where(scene => scene.enabled)
            .Select(scene => scene.path)
            .Where(path => !string.IsNullOrWhiteSpace(path))
            .ToArray();
    }

    private static void PrepareOutputDirectory(string outputPath)
    {
        string directory = Path.GetDirectoryName(outputPath);

        if (string.IsNullOrWhiteSpace(directory))
        {
            throw new InvalidOperationException(
                $"Output path không hợp lệ: {outputPath}");
        }

        Directory.CreateDirectory(directory);

        if (File.Exists(outputPath))
        {
            Log($"Deleting old output: {outputPath}");
            File.Delete(outputPath);
        }
    }

    private static void PrintConfiguration(
        BuildConfiguration configuration)
    {
        Log("Build configuration:");
        Log($"Output: {configuration.OutputPath}");
        Log($"App version: {configuration.AppVersion}");
        Log($"Version code: {configuration.AndroidVersionCode}");
        Log($"App Bundle: {configuration.BuildAppBundle}");
        Log($"Development build: {configuration.DevelopmentBuild}");

        Log(
            "IL2CPP code generation override: " +
            DisplayOverride(configuration.Il2CppCodeGeneration));

        Log(
            "Managed stripping level override: " +
            DisplayOverride(configuration.ManagedStrippingLevel));

        Log(
            "Strip engine code override: " +
            DisplayOverride(configuration.StripEngineCode));

        Log(
            "Minify release override: " +
            DisplayOverride(configuration.MinifyRelease));

        Log($"Product override: {DisplayOverride(configuration.ProductName)}");
        Log($"Bundle ID override: {DisplayOverride(configuration.BundleIdentifier)}");

        Log(
            "Define symbols override: " +
            DisplayOverride(configuration.ScriptingDefineSymbols));
    }

    private static void PrintBuildSummary(BuildSummary summary)
    {
        Log("========================================");
        Log("Unity build summary");
        Log($"Result: {summary.result}");
        Log($"Platform: {summary.platform}");
        Log($"Output: {summary.outputPath}");
        Log($"Duration: {summary.totalTime}");
        Log($"Size: {FormatBytes((long)summary.totalSize)}");
        Log($"Warnings: {summary.totalWarnings}");
        Log($"Errors: {summary.totalErrors}");
        Log("========================================");
    }

    /// <summary>
    /// Ghi build-metadata.json cho cả build thành công lẫn thất bại.
    /// <paramref name="report"/> và <paramref name="configuration"/> có thể
    /// null khi lỗi xảy ra trước lúc Unity kịp build.
    /// </summary>
    private static void TryWriteBuildMetadata(
        BuildReport report,
        BuildConfiguration configuration,
        string errorMessage)
    {
        try
        {
            BuildSummary? summary = null;

            if (report != null)
            {
                summary = report.summary;
            }

            FileInfo outputFile = null;

            if (configuration != null &&
                !string.IsNullOrWhiteSpace(configuration.OutputPath))
            {
                outputFile = new FileInfo(configuration.OutputPath);
            }

            string outputDirectory = outputFile != null
                ? outputFile.DirectoryName
                : Path.Combine(GetProjectPath(), "Builds", "Android");

            if (string.IsNullOrWhiteSpace(outputDirectory))
            {
                Warning("Cannot determine the build metadata directory.");
                return;
            }

            Directory.CreateDirectory(outputDirectory);

            bool outputExists =
                outputFile != null && outputFile.Exists;

            string mappingPath = report != null
                ? TryCopyMappingFile(report, outputDirectory)
                : string.Empty;

            BuildMetadata metadata = new BuildMetadata
            {
                schemaVersion = 2,
                result = summary.HasValue
                    ? summary.Value.result.ToString()
                    : BuildResult.Failed.ToString(),
                errorMessage = errorMessage ?? string.Empty,
                productName = PlayerSettings.productName,
                bundleIdentifier = GetAndroidApplicationIdentifier(),
                versionName = configuration != null
                    ? configuration.AppVersion
                    : PlayerSettings.bundleVersion,
                androidVersionCode =
                    PlayerSettings.Android.bundleVersionCode,
                unityVersion = Application.unityVersion,
                compressionMethod = configuration != null
                    ? GetAndroidCompressionMethod(configuration.BuildAppBundle)
                    : "Unknown",
                scriptingBackend = GetAndroidScriptingBackend(),
                managedStrippingLevel =
                    PlayerSettings
                        .GetManagedStrippingLevel(NamedBuildTarget.Android)
                        .ToString(),
                orientation =
                    PlayerSettings.defaultInterfaceOrientation.ToString(),
                targetArchitectures =
                    PlayerSettings.Android.targetArchitectures.ToString(),
                scriptingDefineSymbols =
                    SplitScriptingDefineSymbols(
                            GetAndroidScriptingDefineSymbols())
                        .Concat(GetAndroidExtraScriptingDefines(configuration))
                        .ToArray(),
                buildAppBundle =
                    configuration != null && configuration.BuildAppBundle,
                outputFileName = outputFile != null
                    ? outputFile.Name
                    : string.Empty,
                outputSizeBytes = outputExists ? outputFile.Length : 0,
                buildDurationSeconds = summary.HasValue
                    ? summary.Value.totalTime.TotalSeconds
                    : 0d,
                warningCount = summary.HasValue
                    ? (int)summary.Value.totalWarnings
                    : 0,
                errorCount = summary.HasValue
                    ? (int)summary.Value.totalErrors
                    : 0,
                mappingFileName = string.IsNullOrWhiteSpace(mappingPath)
                    ? string.Empty
                    : Path.GetFileName(mappingPath),
                mappingSizeBytes = string.IsNullOrWhiteSpace(mappingPath)
                    ? 0
                    : new FileInfo(mappingPath).Length,
                generatedAtUtc = DateTime.UtcNow.ToString("o")
            };

            string metadataPath = Path.Combine(
                outputDirectory,
                "build-metadata.json");

            File.WriteAllText(
                metadataPath,
                JsonUtility.ToJson(metadata, true));

            Log($"Build metadata: {metadataPath}");
        }
        catch (Exception exception)
        {
            Warning(
                "Could not write optional build metadata: " +
                exception.Message);
        }
    }

    /// <summary>
    /// Ghi chuỗi CI version (ví dụ "1.0.0-244") vào StreamingAssets của bản
    /// build để Pearz.CI.PearzBuildInfo đọc lúc chạy. Android làm việc này
    /// trong AndroidBuildInfoPostProcessor; iOS và WebGL ghi thẳng vào output.
    /// </summary>
    private static void WriteBuildInfoFile(string streamingAssetsPath, string ciVersion)
    {
        if (string.IsNullOrWhiteSpace(ciVersion))
            return;

        Directory.CreateDirectory(streamingAssetsPath);
        string path = Path.Combine(
            streamingAssetsPath, AndroidBuildInfoPostProcessor.BuildInfoAssetName);
        File.WriteAllText(path, ciVersion.Trim());
        Log($"Build info ({AndroidBuildInfoPostProcessor.BuildInfoAssetName}): {ciVersion.Trim()}");
    }

    /// <summary>
    /// build-metadata.json của iOS, cạnh thư mục Xcode project (Builds/iOS).
    /// Ghi cả khi export hỏng để Jenkins báo được lý do; report và
    /// configuration có thể null khi lỗi xảy ra trước lúc Unity build.
    /// </summary>
    private static void TryWriteIosBuildMetadata(
        BuildReport report,
        IosBuildConfiguration configuration,
        string errorMessage)
    {
        try
        {
            string outputPath = configuration != null
                ? configuration.OutputPath
                : Path.Combine(GetProjectPath(), "Builds", "iOS", "Unity-iPhone");
            string outputDirectory = Path.GetDirectoryName(outputPath);
            Directory.CreateDirectory(outputDirectory);
            BuildSummary? summary = report != null ? report.summary : null;

            IosBuildMetadata metadata = new IosBuildMetadata
            {
                schemaVersion = 1,
                result = summary.HasValue ? summary.Value.result.ToString() : BuildResult.Failed.ToString(),
                errorMessage = errorMessage ?? string.Empty,
                productName = PlayerSettings.productName,
                bundleIdentifier = GetIosApplicationIdentifier(),
                versionName = PlayerSettings.bundleVersion,
                buildNumber = PlayerSettings.iOS.buildNumber,
                ciVersion = configuration != null ? configuration.CiVersion : string.Empty,
                unityVersion = Application.unityVersion,
                managedStrippingLevel = PlayerSettings.GetManagedStrippingLevel(NamedBuildTarget.iOS).ToString(),
                scriptingDefineSymbols = SplitScriptingDefineSymbols(GetIosScriptingDefineSymbols())
                    .Concat(GetIosExtraScriptingDefines(configuration))
                    .ToArray(),
                buildDurationSeconds = summary.HasValue ? summary.Value.totalTime.TotalSeconds : 0d,
                warningCount = summary.HasValue ? (int)summary.Value.totalWarnings : 0,
                errorCount = summary.HasValue ? (int)summary.Value.totalErrors : 0,
                generatedAtUtc = DateTime.UtcNow.ToString("o")
            };
            File.WriteAllText(Path.Combine(outputDirectory, "build-metadata.json"),
                JsonUtility.ToJson(metadata, true));
        }
        catch (Exception exception)
        {
            Warning("Could not write optional iOS build metadata: " + exception.Message);
        }
    }

    private static void TryWriteWebGLBuildMetadata(
        BuildReport report,
        WebGLBuildConfiguration configuration,
        string errorMessage)
    {
        try
        {
            string outputPath = configuration != null
                ? configuration.OutputPath
                : Path.Combine(GetProjectPath(), "Builds", "WebGL", "site");
            // Metadata nằm cạnh thư mục site, không bị deploy lên Pages.
            string outputDirectory = Path.GetDirectoryName(outputPath);
            Directory.CreateDirectory(outputDirectory);
            BuildSummary? summary = report != null ? report.summary : null;
            string buildDirectory = Path.Combine(outputPath, "Build");
            long outputSize = Directory.Exists(buildDirectory)
                ? new DirectoryInfo(buildDirectory)
                    .GetFiles("*", SearchOption.AllDirectories)
                    .Sum(file => file.Length)
                : 0;

            WebGLBuildMetadata metadata = new WebGLBuildMetadata
            {
                schemaVersion = 1,
                result = summary.HasValue ? summary.Value.result.ToString() : BuildResult.Failed.ToString(),
                errorMessage = errorMessage ?? string.Empty,
                productName = PlayerSettings.productName,
                versionName = PlayerSettings.bundleVersion,
                unityVersion = Application.unityVersion,
                managedStrippingLevel = PlayerSettings.GetManagedStrippingLevel(NamedBuildTarget.WebGL).ToString(),
                scriptingDefineSymbols = SplitScriptingDefineSymbols(GetWebGLScriptingDefineSymbols()),
                outputFileName = Path.GetFileName(outputPath),
                outputSizeBytes = outputSize,
                buildDurationSeconds = summary.HasValue ? summary.Value.totalTime.TotalSeconds : 0d,
                warningCount = summary.HasValue ? (int)summary.Value.totalWarnings : 0,
                errorCount = summary.HasValue ? (int)summary.Value.totalErrors : 0,
                generatedAtUtc = DateTime.UtcNow.ToString("o")
            };
            File.WriteAllText(Path.Combine(outputDirectory, "build-metadata.json"),
                JsonUtility.ToJson(metadata, true));
        }
        catch (Exception exception)
        {
            Warning("Could not write optional WebGL build metadata: " + exception.Message);
        }
    }

    private static string TryCopyMappingFile(
        BuildReport report,
        string outputDirectory)
    {
        try
        {
            string sourcePath = report.GetFiles()
                .Select(file => file.path)
                .Where(path => !string.IsNullOrWhiteSpace(path))
                .FirstOrDefault(path =>
                    string.Equals(
                        Path.GetFileName(path),
                        "mapping.txt",
                        StringComparison.OrdinalIgnoreCase) &&
                    File.Exists(path));

            if (string.IsNullOrWhiteSpace(sourcePath))
            {
                return string.Empty;
            }

            string destinationPath = Path.Combine(
                outputDirectory,
                "mapping.txt");

            if (!string.Equals(
                    Path.GetFullPath(sourcePath),
                    Path.GetFullPath(destinationPath),
                    StringComparison.OrdinalIgnoreCase))
            {
                File.Copy(sourcePath, destinationPath, true);
            }

            Log($"Mapping file: {destinationPath}");
            return destinationPath;
        }
        catch (Exception exception)
        {
            Warning(
                "Could not collect optional mapping.txt: " +
                exception.Message);
            return string.Empty;
        }
    }

    private static string GetAndroidScriptingBackend()
    {
        ScriptingImplementation backend =
            PlayerSettings.GetScriptingBackend(NamedBuildTarget.Android);

        return backend == ScriptingImplementation.IL2CPP
            ? "IL2CPP"
            : "Mono";
    }

    // BuildPipeline.BuildPlayer ignores the Build Settings compression unless
    // it is passed as BuildOptions, and that editor setting lives in the
    // uncommitted Library folder. Pick it from the build type instead: APK
    // builds use Unity's default ZIP compression for the smallest file, AAB
    // release builds use LZ4HC for a small download with fast loading.
    private static string GetAndroidCompressionMethod(bool buildAppBundle)
    {
        return buildAppBundle ? "LZ4HC" : "Default (ZIP)";
    }

    private static BuildOptions GetAndroidCompressionBuildOptions(
        bool buildAppBundle,
        bool developmentBuild)
    {
        Log($"Android compression: {GetAndroidCompressionMethod(buildAppBundle)}");

        BuildOptions options = buildAppBundle
            ? BuildOptions.CompressWithLz4HC
            : BuildOptions.None;

        if (developmentBuild)
        {
            Log("Android Development Build: enabled");
            options |= BuildOptions.Development;
        }

        return options;
    }

    // Bản đưa lên store (AAB, IPA app-store) luôn được biên dịch với RELEASE
    // để game tắt được các đường chỉ dành cho bản test (#if !RELEASE) mà không
    // phụ thuộc vào việc ai đó nhớ điền SCRIPTING_DEFINE_SYMBOLS. Truyền qua
    // extraScriptingDefines: cộng thêm vào define của project/tham số, chỉ có
    // hiệu lực trong lần build này và không ghi vào ProjectSettings, nên build
    // thử (APK, device build) sau đó trong cùng workspace không bị dính.
    private static string[] GetReleaseExtraScriptingDefines(
        bool storeBuild,
        string projectDefines)
    {
        if (!storeBuild)
        {
            return Array.Empty<string>();
        }

        return SplitScriptingDefineSymbols(projectDefines)
                .Contains(ReleaseDefineSymbol)
            ? Array.Empty<string>()
            : new[] { ReleaseDefineSymbol };
    }

    private static string[] GetAndroidExtraScriptingDefines(
        BuildConfiguration configuration)
    {
        return GetReleaseExtraScriptingDefines(
            configuration != null && configuration.BuildAppBundle,
            GetAndroidScriptingDefineSymbols());
    }

    private static string[] GetIosExtraScriptingDefines(
        IosBuildConfiguration configuration)
    {
        return GetReleaseExtraScriptingDefines(
            configuration != null && configuration.StoreBuild,
            GetIosScriptingDefineSymbols());
    }

    private static string[] SplitScriptingDefineSymbols(string value)
    {
        if (string.IsNullOrWhiteSpace(value))
        {
            return Array.Empty<string>();
        }

        return value
            .Split(new[] { ';' }, StringSplitOptions.RemoveEmptyEntries)
            .Select(symbol => symbol.Trim())
            .Where(symbol => !string.IsNullOrWhiteSpace(symbol))
            .Distinct()
            .ToArray();
    }

    private static string GetProjectPath()
    {
        return Path.GetFullPath(
            Path.Combine(Application.dataPath, ".."));
    }

    private static string GetEnvironmentVariable(
        string name,
        string defaultValue = "")
    {
        string value = Environment.GetEnvironmentVariable(name);

        return string.IsNullOrWhiteSpace(value)
            ? defaultValue
            : value.Trim();
    }

    private static string BuildCiVersion(
        string baseVersion,
        string ciBuildNumber)
    {
        if (string.IsNullOrWhiteSpace(ciBuildNumber))
            return baseVersion;

        return string.IsNullOrWhiteSpace(baseVersion)
            ? ciBuildNumber
            : $"{baseVersion}-{ciBuildNumber}";
    }

    private static int GetIntegerEnvironmentVariable(
        string name,
        int defaultValue)
    {
        string value = Environment.GetEnvironmentVariable(name);

        if (string.IsNullOrWhiteSpace(value))
            return defaultValue;

        if (!int.TryParse(value, out int result))
        {
            throw new FormatException(
                $"{name} phải là số nguyên. Giá trị hiện tại: {value}");
        }

        return result;
    }

    private static bool GetBooleanEnvironmentVariable(
        string name,
        bool defaultValue)
    {
        string value = Environment.GetEnvironmentVariable(name);

        if (string.IsNullOrWhiteSpace(value))
            return defaultValue;

        if (value.Equals("true", StringComparison.OrdinalIgnoreCase) ||
            value.Equals("1", StringComparison.OrdinalIgnoreCase) ||
            value.Equals("yes", StringComparison.OrdinalIgnoreCase))
        {
            return true;
        }

        if (value.Equals("false", StringComparison.OrdinalIgnoreCase) ||
            value.Equals("0", StringComparison.OrdinalIgnoreCase) ||
            value.Equals("no", StringComparison.OrdinalIgnoreCase))
        {
            return false;
        }

        throw new FormatException(
            $"{name} phải là true/false, 1/0 hoặc yes/no. " +
            $"Giá trị hiện tại: {value}");
    }

    private static bool? GetNullableBooleanEnvironmentVariable(string name)
    {
        string value = Environment.GetEnvironmentVariable(name);

        if (string.IsNullOrWhiteSpace(value))
            return null;

        return GetBooleanEnvironmentVariable(name, false);
    }

    private static string DisplayOverride(string value)
    {
        return string.IsNullOrWhiteSpace(value)
            ? "(keep Project Settings)"
            : value;
    }

    private static string DisplayOverride(bool? value)
    {
        return value.HasValue
            ? value.Value.ToString()
            : "(keep Project Settings)";
    }

    private static string FormatBytes(long bytes)
    {
        string[] units     = { "B", "KB", "MB", "GB", "TB" };
        double   size      = bytes;
        int      unitIndex = 0;

        while (size >= 1024 && unitIndex < units.Length - 1)
        {
            size /= 1024;
            unitIndex++;
        }

        return $"{size:0.##} {units[unitIndex]}";
    }

    private static void ExitBatchMode(int exitCode)
    {
        if (Application.isBatchMode)
        {
            EditorApplication.Exit(exitCode);
        }
    }

    private static void SetAndroidApplicationIdentifier(string value)
    {
#if UNITY_2021_2_OR_NEWER
        PlayerSettings.SetApplicationIdentifier(
            NamedBuildTarget.Android,
            value);
#else
        PlayerSettings.SetApplicationIdentifier(
            BuildTargetGroup.Android,
            value);
#endif
    }

    private static string GetAndroidApplicationIdentifier()
    {
#if UNITY_2021_2_OR_NEWER
        return PlayerSettings.GetApplicationIdentifier(
            NamedBuildTarget.Android);
#else
        return PlayerSettings.GetApplicationIdentifier(
            BuildTargetGroup.Android);
#endif
    }

    private static void SetAndroidScriptingDefineSymbols(string value)
    {
#if UNITY_2021_2_OR_NEWER
        PlayerSettings.SetScriptingDefineSymbols(
            NamedBuildTarget.Android,
            value);
#else
        PlayerSettings.SetScriptingDefineSymbolsForGroup(
            BuildTargetGroup.Android,
            value);
#endif
    }

    private static string GetAndroidScriptingDefineSymbols()
    {
#if UNITY_2021_2_OR_NEWER
        return PlayerSettings.GetScriptingDefineSymbols(
            NamedBuildTarget.Android);
#else
        return PlayerSettings.GetScriptingDefineSymbolsForGroup(
            BuildTargetGroup.Android);
#endif
    }

    private static void SetIosApplicationIdentifier(string value)
    {
#if UNITY_2021_2_OR_NEWER
        PlayerSettings.SetApplicationIdentifier(NamedBuildTarget.iOS, value);
#else
        PlayerSettings.SetApplicationIdentifier(BuildTargetGroup.iOS, value);
#endif
    }

    private static void SetIosScriptingDefineSymbols(string value)
    {
#if UNITY_2021_2_OR_NEWER
        PlayerSettings.SetScriptingDefineSymbols(NamedBuildTarget.iOS, value);
#else
        PlayerSettings.SetScriptingDefineSymbolsForGroup(BuildTargetGroup.iOS, value);
#endif
    }

    private static string GetIosApplicationIdentifier()
    {
#if UNITY_2021_2_OR_NEWER
        return PlayerSettings.GetApplicationIdentifier(NamedBuildTarget.iOS);
#else
        return PlayerSettings.GetApplicationIdentifier(BuildTargetGroup.iOS);
#endif
    }

    private static string GetIosScriptingDefineSymbols()
    {
#if UNITY_2021_2_OR_NEWER
        return PlayerSettings.GetScriptingDefineSymbols(NamedBuildTarget.iOS);
#else
        return PlayerSettings.GetScriptingDefineSymbolsForGroup(BuildTargetGroup.iOS);
#endif
    }

    private static void SetWebGLScriptingDefineSymbols(string value)
    {
#if UNITY_2021_2_OR_NEWER
        PlayerSettings.SetScriptingDefineSymbols(NamedBuildTarget.WebGL, value);
#else
        PlayerSettings.SetScriptingDefineSymbolsForGroup(BuildTargetGroup.WebGL, value);
#endif
    }

    private static string GetWebGLScriptingDefineSymbols()
    {
#if UNITY_2021_2_OR_NEWER
        return PlayerSettings.GetScriptingDefineSymbols(NamedBuildTarget.WebGL);
#else
        return PlayerSettings.GetScriptingDefineSymbolsForGroup(BuildTargetGroup.WebGL);
#endif
    }

    private static void Log(string message) { Debug.Log($"{LogPrefix} {message}"); }

    private static void Warning(string message)
    {
        Debug.LogWarning($"{LogPrefix} {message}");
    }

    private static void Error(string message) { Debug.LogError($"{LogPrefix} {message}"); }

    [Serializable]
    private sealed class BuildMetadata
    {
        public int      schemaVersion;
        public string   result;
        public string   errorMessage;
        public string   productName;
        public string   bundleIdentifier;
        public string   versionName;
        public int      androidVersionCode;
        public string   unityVersion;
        public string   compressionMethod;
        public string   scriptingBackend;
        public string   managedStrippingLevel;
        public string   orientation;
        public string   targetArchitectures;
        public string[] scriptingDefineSymbols;
        public bool     buildAppBundle;
        public string   outputFileName;
        public long     outputSizeBytes;
        public double   buildDurationSeconds;
        public int      warningCount;
        public int      errorCount;
        public string   mappingFileName;
        public long     mappingSizeBytes;
        public string   generatedAtUtc;
    }

    private sealed class BuildConfiguration
    {
        public string OutputPath            { get; set; }
        public bool   BuildAppBundle        { get; set; }
        public bool   DevelopmentBuild      { get; set; }
        public string AndroidCreateSymbols  { get; set; }

        public string Il2CppCodeGeneration  { get; set; }
        public string ManagedStrippingLevel { get; set; }
        public bool?  StripEngineCode       { get; set; }
        public bool?  MinifyRelease         { get; set; }

        public string ProductName            { get; set; }
        public string BundleIdentifier       { get; set; }
        public string ScriptingDefineSymbols { get; set; }

        public string ProjectBundleVersion { get; set; }
        public string AppVersion         { get; set; }
        public int    AndroidVersionCode { get; set; }

        public string KeystorePath     { get; set; }
        public string KeystorePassword { get; set; }
        public string KeyAliasName     { get; set; }
        public string KeyAliasPassword { get; set; }
    }
    private sealed class IosBuildConfiguration
    {
        public string OutputPath { get; set; }
        public string ProductName { get; set; }
        public string BundleIdentifier { get; set; }
        public string ScriptingDefineSymbols { get; set; }
        public string AppVersion { get; set; }
        public string BuildNumber { get; set; }
        public string CiVersion { get; set; }
        public bool StoreBuild { get; set; }
        public string Il2CppCodeGeneration { get; set; }
        public string ManagedStrippingLevel { get; set; }
        public bool? StripEngineCode { get; set; }
    }

    private sealed class WebGLBuildConfiguration
    {
        public string OutputPath { get; set; }
        public bool DevelopmentBuild { get; set; }
        public string ProductName { get; set; }
        public string ScriptingDefineSymbols { get; set; }
        public string AppVersion { get; set; }
        public string CiVersion { get; set; }
        public string Il2CppCodeGeneration { get; set; }
        public string ManagedStrippingLevel { get; set; }
        public bool? StripEngineCode { get; set; }
    }

    [Serializable]
    private sealed class IosBuildMetadata
    {
        public int schemaVersion;
        public string result;
        public string errorMessage;
        public string productName;
        public string bundleIdentifier;
        public string versionName;
        public string buildNumber;
        public string ciVersion;
        public string unityVersion;
        public string managedStrippingLevel;
        public string[] scriptingDefineSymbols;
        public double buildDurationSeconds;
        public int warningCount;
        public int errorCount;
        public string generatedAtUtc;
    }

    [Serializable]
    private sealed class WebGLBuildMetadata
    {
        public int schemaVersion;
        public string result;
        public string errorMessage;
        public string productName;
        public string versionName;
        public string unityVersion;
        public string managedStrippingLevel;
        public string[] scriptingDefineSymbols;
        public string outputFileName;
        public long outputSizeBytes;
        public double buildDurationSeconds;
        public int warningCount;
        public int errorCount;
        public string generatedAtUtc;
    }
}

/// <summary>
/// Writes the CI build info (e.g. "1.0.0-244") into the generated Android
/// project as a StreamingAssets file. For AAB builds it also patches only the
/// generated launcher Gradle project to give Google Play a version name based
/// on its version code, without changing ProjectSettings.
/// </summary>
internal sealed class AndroidBuildInfoPostProcessor :
    UnityEditor.Android.IPostGenerateGradleAndroidProject
{
    // File asset chèn vào StreamingAssets. Game đọc qua UnityWebRequest tại
    // Path.Combine(Application.streamingAssetsPath, "pearz-build-info.txt").
    internal const string BuildInfoAssetName = "pearz-build-info.txt";

    private static string buildInfo;
    private static string baseVersionName;
    private static string aabVersionName;
    private static string aabVersionNameRestorePath;

    // Chạy sau cùng (int.MaxValue) để nếu có post-processor khác đang
    // regenerate assets/, ta ghi sau chúng và giá trị của ta thắng.
    public int callbackOrder => int.MaxValue;

    internal static void SetBuildInfo(string value)
    {
        buildInfo = value;
    }

    internal static void ClearBuildInfo()
    {
        buildInfo = null;
    }

    internal static void SetAndroidVersionNames(
        string baseValue,
        string aabValue)
    {
        baseVersionName = baseValue;
        aabVersionName = aabValue;
    }

    internal static void RestoreBaseVersionName()
    {
        if (string.IsNullOrWhiteSpace(aabVersionNameRestorePath) ||
            string.IsNullOrWhiteSpace(baseVersionName))
        {
            return;
        }

        SetGeneratedVersionName(
            aabVersionNameRestorePath,
            baseVersionName,
            "Restored Android Gradle project version name");
    }

    internal static void ClearAndroidVersionNames()
    {
        baseVersionName = null;
        aabVersionName = null;
        aabVersionNameRestorePath = null;
    }

    public void OnPostGenerateGradleAndroidProject(string path)
    {
        string generatedProjectPath = Path.GetFullPath(path);

        if (!string.IsNullOrWhiteSpace(buildInfo))
            WriteBuildInfoAsset(generatedProjectPath);

        if (!string.IsNullOrWhiteSpace(baseVersionName))
        {
            string versionName = string.IsNullOrWhiteSpace(aabVersionName)
                ? baseVersionName
                : aabVersionName;
            string launcherBuildGradlePath = GetLauncherBuildGradlePath(
                generatedProjectPath);

            SetGeneratedVersionName(
                launcherBuildGradlePath,
                versionName,
                string.IsNullOrWhiteSpace(aabVersionName)
                    ? "Verified Android APK version name"
                    : "Applied Android AAB version name");

            if (!string.IsNullOrWhiteSpace(aabVersionName))
                aabVersionNameRestorePath = launcherBuildGradlePath;
        }
    }

    private static void WriteBuildInfoAsset(string generatedProjectPath)
    {

        // path đã là unityLibrary; assets nằm ở src/main/assets.
        string assetsDir = Path.Combine(
            generatedProjectPath, "src", "main", "assets");

        if (!Directory.Exists(assetsDir))
        {
            // Một số phiên bản Unity gọi callback với đường dẫn root Gradle,
            // lúc đó unityLibrary là thư mục con.
            string alt = Path.Combine(
                generatedProjectPath, "unityLibrary", "src", "main", "assets");
            if (Directory.Exists(alt))
                assetsDir = alt;
            else
                Directory.CreateDirectory(assetsDir);
        }

        string assetPath = Path.Combine(assetsDir, BuildInfoAssetName);

        // UTF-8 không BOM; StreamingAssets đọc thô nên viết plain text.
        string newContent = buildInfo.Trim();

        // Chỉ ghi khi nội dung khác — giữ mergeReleaseAssets UP-TO-DATE giữa
        // các build có cùng build number (ví dụ retry sau khi lỗi Gradle).
        if (File.Exists(assetPath))
        {
            string existing = File.ReadAllText(assetPath);
            if (string.Equals(existing, newContent, StringComparison.Ordinal))
            {
                Debug.Log(
                    "[Pearz.CI] Android build info asset already matches: " +
                    newContent);
                return;
            }
        }

        File.WriteAllText(assetPath, newContent);
        Debug.Log(
            "[Pearz.CI] Wrote Android build info asset " +
            $"({BuildInfoAssetName}): {newContent}");
    }

    private static string GetLauncherBuildGradlePath(string generatedProjectPath)
    {
        string launcherBuildGradlePath = Path.Combine(
            generatedProjectPath, "..", "launcher", "build.gradle");

        if (!File.Exists(launcherBuildGradlePath))
        {
            launcherBuildGradlePath = Path.Combine(
                generatedProjectPath, "launcher", "build.gradle");
        }

        if (!File.Exists(launcherBuildGradlePath))
        {
            throw new FileNotFoundException(
                "Could not find the generated Android launcher build.gradle.",
                launcherBuildGradlePath);
        }

        return launcherBuildGradlePath;
    }

    private static void SetGeneratedVersionName(
        string launcherBuildGradlePath,
        string versionName,
        string logAction)
    {
        if (versionName.IndexOfAny(new[] { '\r', '\n' }) >= 0)
        {
            throw new InvalidOperationException(
                "Android AAB versionName must not contain a line break.");
        }

        string contents = File.ReadAllText(launcherBuildGradlePath);
        string escapedVersionName = versionName
            .Replace("\\", "\\\\")
            .Replace("\"", "\\\"");

        Regex versionNamePattern = new Regex(
            @"(?m)^(?<indent>\s*)versionName\s+.+$",
            RegexOptions.CultureInvariant);

        int replacementCount = 0;
        string updatedContents = versionNamePattern.Replace(
            contents,
            match =>
            {
                replacementCount++;
                return match.Groups["indent"].Value +
                    "versionName \"" + escapedVersionName + "\"";
            });

        if (replacementCount != 1)
        {
            throw new InvalidOperationException(
                "Expected exactly one versionName entry in the generated " +
                $"launcher build.gradle, but found {replacementCount}.");
        }

        if (string.Equals(contents, updatedContents, StringComparison.Ordinal))
        {
            Debug.Log($"[Pearz.CI] {logAction}: already matches {versionName}");
            return;
        }

        File.WriteAllText(launcherBuildGradlePath, updatedContents);
        Debug.Log(
            $"[Pearz.CI] {logAction}: {versionName}");
    }
}
}

#endif
