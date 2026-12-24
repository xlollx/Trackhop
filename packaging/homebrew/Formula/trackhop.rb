# Trackhop Desktop for Homebrew on Linux (x86_64), from the release's Linux .tar.gz: the program with its
# own Java runtime. macOS uses the cask (Casks/trackhop.rb). PREPARED, NOT PUBLISHED: it goes to the
# tap's Formula/ folder (packaging/README.md, "Homebrew on Linux"), where the tap's update workflow
# keeps `version` and `sha256` current as it does for the cask: here they are a template and stay old.
class Trackhop < Formula
  desc "Keep playlists in sync between music services"
  homepage "https://trackhop.org/"
  version "2.2.6"
  url "https://github.com/xlollx/Trackhop/releases/download/server-v#{version}/Trackhop-Desktop-v#{version}-linux.tar.gz"
  sha256 "LINUX_X64_SHA256"
  license "AGPL-3.0-only"

  livecheck do
    url "https://github.com/xlollx/Trackhop"
    regex(/^server-v(\d+(?:\.\d+)+)$/i)
    strategy :github_releases
  end

  depends_on :linux
  depends_on arch: :x86_64

  def install
    libexec.install Dir["*"]
    bin.install_symbolic libexec/"bin/Trackhop" => "trackhop-app"
    bin.install_symbolic libexec/"bin/trackhop-cli" => "trackhop"
    bin.install_symbolic libexec/"bin/trackhop-cli" => "trackhop-cli"
  end

  def caveats
    <<~EOS
      The command line is `trackhop` (Trackhop must be running). Start Trackhop with `trackhop-app`;
      it needs GTK 3 and WebKitGTK 4.1 from your distribution for its window (without them its pages
      open in the browser at http://127.0.0.1:8642).
      Guide: https://trackhop.org/guide/cli
    EOS
  end

  test do
    assert_match "trackhop", shell_output("#{bin}/trackhop --help 2>&1")
  end
end
