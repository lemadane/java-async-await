#!/usr/bin/env bash
set -euo pipefail

PROJECT_ROOT=$(pwd)
CONSUMER_DIR=$(mktemp -d)
trap 'rm -rf "$CONSUMER_DIR"' EXIT
export LIBRARY_VERSION=$(sed -n 's/^version=//p' gradle.properties | tr -d '[:space:]')
mkdir -p "$CONSUMER_DIR/src/main/java"
printf "rootProject.name = 'github-packages-consumer'\n" > "$CONSUMER_DIR/settings.gradle"
cat > "$CONSUMER_DIR/build.gradle" <<'GRADLE'
plugins { id 'application' }
repositories {
    mavenCentral()
    exclusiveContent {
        forRepository {
            maven {
                url = uri('https://maven.pkg.github.com/lemadane/java-concur')
                credentials {
                    username = System.getenv('GITHUB_ACTOR')
                    password = System.getenv('GITHUB_TOKEN')
                }
            }
        }
        filter { includeGroup('com.lemadane.concur') }
    }
}
dependencies {
    implementation "com.lemadane.concur:java-concur-spring-boot-starter:${System.getenv('LIBRARY_VERSION')}"
    implementation 'org.springframework.boot:spring-boot-starter:3.4.3'
}
application { mainClass = 'PublishedLibrarySmoke' }
GRADLE
cat > "$CONSUMER_DIR/src/main/java/PublishedLibrarySmoke.java" <<'JAVA'
import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurRuntime;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
public class PublishedLibrarySmoke {
    public static void main(String[] args) {
        if (!"published".equals(Concur.start(() -> "published").await())) {
            throw new AssertionError("Core API failed");
        }
        try (var context = new SpringApplicationBuilder(PublishedLibrarySmoke.class)
                .web(WebApplicationType.NONE).run()) {
            ConcurRuntime runtime = context.getBean(ConcurRuntime.class);
            String name = runtime.start(() -> Thread.currentThread().getName()).await();
            if (!name.startsWith("java-concur-")) throw new AssertionError(name);
        }
        System.out.println("PUBLISHED_LIBRARY_SMOKE_OK");
    }
}
JAVA
"$PROJECT_ROOT/gradlew" -p "$CONSUMER_DIR" --no-daemon --no-configuration-cache --refresh-dependencies run
