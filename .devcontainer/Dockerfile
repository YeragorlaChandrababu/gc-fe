FROM mcr.microsoft.com/devcontainers/base:ubuntu-24.04

# Codespaces supplies an x86_64 Linux VM. The AOSP Android 35 image matches Android CI.
ENV JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=/opt/android-sdk
ENV GRADLE_HOME=/opt/gradle/gradle-8.11.1
ENV PATH=${JAVA_HOME}/bin:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${ANDROID_HOME}/emulator:${GRADLE_HOME}/bin:${PATH}

USER root
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    openjdk-17-jdk-headless curl unzip ca-certificates acl openssl python3 \
    xvfb x11-utils x11vnc openbox novnc websockify fonts-dejavu-core \
    libgl1 libegl1 libgl1-mesa-dri libvulkan1 mesa-vulkan-drivers \
    libnss3 libpulse0 libasound2t64 libdbus-1-3 libx11-xcb1 libsm6 libxtst6 libxi6 \
    libxkbcommon-x11-0 libxcb-cursor0 libxcb-xinerama0 libxcb-randr0 libxcb-shape0 \
    libxcb-xfixes0 libxcb-render-util0 libxcb-image0 libxcb-keysyms1 libxcb-icccm4 \
    && rm -rf /var/lib/apt/lists/*

# Verify the upstream archives before extracting them.
RUN mkdir -p "$ANDROID_HOME/cmdline-tools" /opt/gradle /tmp/gc-sdk \
    && curl --fail --location --retry 3 -o /tmp/gc-sdk/android.zip \
      https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip \
    && echo '4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583  /tmp/gc-sdk/android.zip' | sha256sum -c - \
    && unzip -q /tmp/gc-sdk/android.zip -d /tmp/gc-sdk \
    && mv /tmp/gc-sdk/cmdline-tools "$ANDROID_HOME/cmdline-tools/latest" \
    && curl --fail --location --retry 3 -o /tmp/gc-sdk/gradle.zip \
      https://services.gradle.org/distributions/gradle-8.11.1-bin.zip \
    && echo 'f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6  /tmp/gc-sdk/gradle.zip' | sha256sum -c - \
    && unzip -q /tmp/gc-sdk/gradle.zip -d /opt/gradle \
    && rm -rf /tmp/gc-sdk

# The SDK license prompt is non-interactive in this disposable development image.
# POSIX shell reports sdkmanager's status when yes exits on a closed pipe.
RUN yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses >/dev/null
RUN sdkmanager --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-36" \
    "build-tools;35.0.0" "emulator" "system-images;android-35;default;x86_64" \
    && chown -R vscode:vscode "$ANDROID_HOME" \
    && test -f /usr/share/novnc/vnc.html \
    && java -version && gradle --version

USER vscode
