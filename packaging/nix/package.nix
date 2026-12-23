# Trackhop Desktop for nixpkgs (pkgs/by-name/tr/trackhop/package.nix), from the Linux .tar.gz of its GitHub
# release: the program and its own Java runtime, patched to find Nix's libraries. PREPARED, NOT SUBMITTED:
# packaging/README.md ("nixpkgs") has what to do. A template: put the current server/VERSION and its hash when
# submitting it. `hash` is the release's SHA-256 in SRI form
# (nix hash convert --hash-algo sha256 --to sri <hex>); try it with
#   nix-build -E 'with import <nixpkgs> {}; callPackage ./packaging/nix/package.nix {}'
{
  lib,
  stdenv,
  fetchurl,
  autoPatchelfHook,
  makeWrapper,
  gtk3,
  webkitgtk_4_1,
  alsa-lib,
  zlib,
  libXtst,
  libXi,
  libXrender,
  libX11,
  libXext,
  freetype,
}:

stdenv.mkDerivation (finalAttrs: {
  pname = "trackhop";
  version = "2.2.6"; # the release's server/VERSION
  src = fetchurl {
    url = "https://github.com/xlollx/Trackhop/releases/download/server-v${finalAttrs.version}/Trackhop-Desktop-v${finalAttrs.version}-linux.tar.gz";
    hash = lib.fakeHash;
  };

  nativeBuildInputs = [
    autoPatchelfHook
    makeWrapper
  ];
  buildInputs = [
    stdenv.cc.cc.lib
    gtk3
    webkitgtk_4_1
    alsa-lib
    zlib
    libXtst
    libXi
    libXrender
    libX11
    libXext
    freetype
  ];

  sourceRoot = "Trackhop";
  dontBuild = true;
  dontStrip = true; # the bundled runtime

  installPhase = ''
    runHook preInstall
    mkdir -p $out/opt $out/bin $out/share/pixmaps
    cp -a . $out/opt/trackhop
    # `trackhop` starts Desktop; `trackhop-cli` is the command line (docs/guide/cli.md).
    makeWrapper $out/opt/trackhop/bin/Trackhop $out/bin/trackhop
    makeWrapper $out/opt/trackhop/bin/trackhop-cli $out/bin/trackhop-cli
    install -Dm644 lib/Trackhop.png $out/share/pixmaps/trackhop.png
    runHook postInstall
  '';

  meta = {
    description = "Keeps your playlists in sync between music services";
    homepage = "https://trackhop.org";
    changelog = "https://github.com/xlollx/Trackhop/releases/tag/server-v${finalAttrs.version}";
    license = lib.licenses.agpl3Only;
    mainProgram = "trackhop";
    platforms = [ "x86_64-linux" ];
    sourceProvenance = [
      lib.sourceTypes.binaryNativeCode
      lib.sourceTypes.binaryBytecode
    ];
  };
})
