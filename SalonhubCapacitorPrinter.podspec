require 'json'

package = JSON.parse(File.read(File.join(__dir__, 'package.json')))

Pod::Spec.new do |s|
  s.name = 'SalonhubCapacitorPrinter'
  s.version = package['version']
  s.summary = package['description']
  s.license = package['license']
  s.homepage = 'https://github.com/Salonhub/CapacitorPrinter'
  s.author = package['author']
  s.source = { :git => 'https://github.com/Salonhub/CapacitorPrinter.git', :tag => s.version.to_s }
  s.source_files = 'ios/Plugin/**/*.{swift,h,m}'

  # Matches the Application's own floor, which the Star and Epson plugins set.
  # Nothing here needs it — UIPrintInteractionController is ancient — but a pod
  # below the app's target only produces a warning and a confusing build matrix.
  s.ios.deployment_target = '15.0'

  s.dependency 'Capacitor'

  s.swift_version = '5.1'
end
