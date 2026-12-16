#!/bin/bash
set -e
set -a; . ~/workspace/toolchain/proxy.env; set +a
export JAVA_HOME=~/workspace/toolchain/jdk21
export ANDROID_HOME=~/workspace/toolchain/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
unset http_proxy https_proxy HTTP_PROXY HTTPS_PROXY all_proxy ALL_PROXY
export GRADLE_OPTS="-Djavax.net.ssl.trustStore=$HOME/workspace/toolchain/cacerts -Djavax.net.ssl.trustStorePassword=changeit -Dhttps.proxyHost=$PROXY_HOST -Dhttps.proxyPort=$PROXY_PORT -Dhttps.proxyUser=$PROXY_USER -Dhttps.proxyPassword=$PROXY_PASS -Dhttp.proxyHost=$PROXY_HOST -Dhttp.proxyPort=$PROXY_PORT -Dhttp.proxyUser=$PROXY_USER -Dhttp.proxyPassword=$PROXY_PASS"
cd ~/workspace/muse-switcher-android
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew assembleRelease --no-daemon -Djavax.net.ssl.trustStore=$HOME/workspace/toolchain/cacerts -Djavax.net.ssl.trustStorePassword=changeit -Dhttps.proxyHost=$PROXY_HOST -Dhttps.proxyPort=$PROXY_PORT -Dhttps.proxyUser=$PROXY_USER -Dhttps.proxyPassword=$PROXY_PASS -Dhttp.proxyHost=$PROXY_HOST -Dhttp.proxyPort=$PROXY_PORT -Dhttp.proxyUser=$PROXY_USER -Dhttp.proxyPassword=$PROXY_PASS "$@"
