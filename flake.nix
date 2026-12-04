{
  description = "LiquidBounce development environment";

  inputs = { nixpkgs.url = "github:NixOS/nixpkgs/nixos-26.05"; };

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = nixpkgs.legacyPackages.${system};

      # nixpkgs freetype 2.14.2 compiles the harfbuzz shaper in by default
      # (FT_CONFIG_OPTION_USE_HARFBUZZ) and dlopens libharfbuzz.so.0 at runtime.
      # The modern harfbuzz (12/13) pulled in by pango/cairo/gtk3 is ABI-
      # incompatible with that 2023-era shaper, which segfaults the JVM in
      # sun.font (FT_Load_Glyph -> af_shaper_get_coverage_hb) while rendering
      # LiquidBounce's font atlas, crashing runClient. Rebuild freetype with
      # the harfbuzz shaper disabled so it never touches harfbuzz.
      freetype = pkgs.freetype.overrideAttrs (o: {
        configureFlags = (o.configureFlags or [ ]) ++ [ "--without-harfbuzz" ];
      });

      jcef_upstream = pkgs.fetchFromGitHub {
        owner = "CCBlueX";
        repo = "java-cef";
        rev = "5f76004a4e7c63342e958c5727587af4bbb62f64";
        hash = "sha256-rimlfNiXhdzsspfc6IZP4QE7SpPKtEydY5GPNCx1rO0=";
      };
      # Upstream's default.nix lags behind its own sources: stale hash for the prebuilt CEF binary, and the native
      # build now also needs pkg-config and glib.
      jcef_src = pkgs.runCommand "java-cef-src" { } ''
        cp -r ${jcef_upstream} $out
        chmod -R +w $out
        substituteInPlace $out/default.nix \
          --replace-fail "sha256-8qZCfpYPgAABhLQXvW7ZIcFxU29EiHllB9n+YH2AGXw=" \
                         "sha256-aMxPi3b2o+3Uxt/+6AGv7CfliXc81/1XVlS2XdlfFYU="
        substituteInPlace $out/default.nix \
          --replace-fail "    cmake
" "    cmake
    pkg-config
" \
          --replace-fail "    boost
" "    boost
    glib
"
      '';
      jcef = pkgs.callPackage jcef_src { };
      libs = with pkgs; [
        alsa-lib
        atk
        at-spi2-atk
        at-spi2-core
        cairo
        cups
        dbus
        expat
        flite
        git
        glib
        sdl3
        gtk3
        libGL
        libX11
        libXcomposite
        libXcursor
        libXdamage
        libdrm
        libXext
        libXfixes
        libXi
        libgbm
        libpulseaudio
        libxcb
        libxkbcommon
        libxshmfence
        libXrandr
    
        # CEF (chromium) dependencies
        # libcef
    
        nodejs_24
        nspr
        nss
        openal
        pango
        pciutils
    
        # Provides libstdc++.so.6 / libgcc_s.so.1 needed by LWJGL's bundled
        # libopenal.so at runtime (without it runClient crashes on startup).
        stdenv.cc.cc.lib
    
        temurin-bin-25
        vulkan-loader
        wayland
      ];
      # Must come BEFORE the JDK on the library path so the JDK's libfontmanager
      # resolves libfreetype.so to the harfbuzz-free build above instead of the
      # bundled/stock one (which crashes on modern harfbuzz).
      libraryPath = pkgs.lib.makeLibraryPath ([ freetype ] ++ libs);

    in {
      devShells.${system}.default = pkgs.mkShell {
        packages = [ freetype ] ++ libs;
        buildInputs = libs;

        # /run/opengl-driver/lib holds the host GPU driver (EGL/GLX/Vulkan ICD).
        LD_LIBRARY_PATH = "${freetype}/lib:${libraryPath}:/run/opengl-driver/lib";
        # Minecraft 26.3 creates its OpenGL windows through SDL. On Wayland, SDL (and LWJGL, which prefers EGL there)
        # use NVIDIA's EGL, whose display turns invalid right after the first context is created
        # (EGL_BAD_DISPLAY on the next window), so run through XWayland with GLX instead.
        SDL_VIDEODRIVER = "x11";
        JAVA_TOOL_OPTIONS = "-Dorg.lwjgl.opengl.contextAPI=native";
        # The browser's accelerated paint forces EGL on X11, which cannot create a window surface here.
        LB_BROWSER_DISABLE_ACCELERATION = "true";
        PROVIDED_JCEF_PATH = "${jcef}";
      };
    };
  nixConfig.bash-prompt-suffix = "[liquidbounce] ";
}
