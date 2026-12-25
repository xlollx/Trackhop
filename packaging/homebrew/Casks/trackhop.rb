# A template: the version and the checksum here stay old. The current ones are in 
# https://github.com/xlollx/homebrew-tap (its own workflow updates them).
cask "trackhop" do
  arch arm: "arm64", intel: "x64"

  version "0.5.4"
  sha256 arm:   "ARM64_SHA256",
         intel: "X64_SHA256"

  url "https://github.com/xlollx/Trackhop/releases/download/server-v#{version}/Trackhop-Desktop-v#{version}-macos-#{arch}.dmg"
  name "Trackhop Desktop"
  desc "Keep playlists in sync between music services"
  homepage "https://trackhop.org/"

  # Desktop's releases are server-v<version> prereleases: never GitHub's "latest".
  livecheck do
    url "https://github.com/xlollx/Trackhop"
    regex(/^server-v(\d+(?:\.\d+)+)$/i)
    strategy :github_releases
  end

  depends_on macos: ">= :big_sur"

  app "Trackhop.app"
  binary "#{appdir}/Trackhop.app/Contents/MacOS/trackhop-cli", target: "trackhop"

  zap trash: "~/Library/Application Support/Trackhop"

  caveats <<~EOS
    Trackhop is not signed with Apple's developer certificate. The first time, macOS refuses to
    open it: open System Settings > Privacy & Security and choose "Open Anyway" for Trackhop.
    Guide: https://trackhop.org/guide/desktop#macos
    The command line is `trackhop` (Trackhop must be running).
  EOS
end
