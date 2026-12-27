# For apps that use CocoaPods instead of the Swift Package Manager.
Pod::Spec.new do |s|
  s.name             = 'peephole_flutter'
  s.version          = '0.2.0'
  s.summary          = 'Shows the network traffic of Flutter apps in the Peephole tools.'
  s.homepage         = 'https://github.com/Tamrakar182/PeepHole'
  s.license          = { :file => '../LICENSE' }
  s.author           = 'Manjul Tamrakar'
  s.source           = { :path => '.' }
  s.source_files     = 'peephole_flutter/Sources/peephole_flutter/**/*.swift'
  s.vendored_frameworks = 'peephole_flutter/Frameworks/PeepholeCore.xcframework'
  s.dependency 'Flutter'
  s.platform = :ios, '15.0'
  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES' }
  s.swift_version = '5.0'
end
