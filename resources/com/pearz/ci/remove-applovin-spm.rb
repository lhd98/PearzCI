require 'xcodeproj'

# Gỡ Swift Package LÕI của AppLovin (AppLovin-MAX-Swift-Package) khi AppLovinSDK đã
# có qua CocoaPods, tránh "Multiple commands produce AppLovinSDK.framework".
#
# KHÔNG đụng package adapter (AppLovin-MAX-Swift-Package-<Network>): EDM4U >= 1.2.187
# bật SPM thì bỏ pod adapter khỏi Podfile (replacesPod) và thêm adapter qua SPM —
# gỡ chúng là app mất toàn bộ mediation mà build vẫn qua. Gặp adapter qua SPM thì
# dừng build và chỉ cách tắt SPM để adapter quay về CocoaPods.
CORE_URL    = %r{/applovin-max-swift-package(\.git)?/?\z}i
ADAPTER_URL = %r{/applovin-max-swift-package-[^/]+?(\.git)?/?\z}i

project = Xcodeproj::Project.open(ARGV.fetch(0))
references = project.root_object.package_references.select do |reference|
  reference.isa == 'XCRemoteSwiftPackageReference'
end

adapters = references.select { |reference| reference.repositoryURL.to_s =~ ADAPTER_URL }
unless adapters.empty?
  warn 'ERROR: AppLovin MAX mediation adapters are added through Swift Package Manager:'
  adapters.each { |reference| warn "  - #{reference.repositoryURL}" }
  warn 'AppLovinSDK also comes from CocoaPods, so the app would ship two AppLovinSDK copies.'
  warn 'Disable SPM in the External Dependency Manager so the adapters use CocoaPods: add'
  warn '  <projectSetting name="Google.IOSResolver.SwiftPackageManagerEnabled" value="False" />'
  warn 'to ProjectSettings/GvhProjectSettings.xml (Assets > External Dependency Manager >'
  warn 'iOS Resolver > Settings), commit it and rebuild.'
  exit 2
end

packages = references.select { |reference| reference.repositoryURL.to_s =~ CORE_URL }
products = project.objects.select do |object|
  object.isa == 'XCSwiftPackageProductDependency' &&
    packages.include?(object.package)
end
project.targets.each do |target|
  next unless target.respond_to?(:package_product_dependencies)
  products.each { |product| target.package_product_dependencies.delete(product) }
end
products.each(&:remove_from_project)
packages.each(&:remove_from_project)
project.save
puts "Removed #{packages.size} AppLovin core Swift package reference(s)."
