Import("env")

#the host tests derive pbkdf2 and decode base64 with the same mbedtls sources as the firmware
#only the modules they need are built, with the small config in test/host_mbedtls_config.h
from os.path import join

package = env.PioPlatform().get_package_dir("framework-espidf")
mbedtls = join(package, "components", "mbedtls", "mbedtls")
modules = ["base64", "constant_time", "md", "pkcs5", "platform", "platform_util", "sha256"]

env.Append(
    CPPPATH=[join(mbedtls, "include"), join("$PROJECT_DIR", "test")],
    CPPDEFINES=[("MBEDTLS_CONFIG_FILE", '\\"host_mbedtls_config.h\\"')],
)
env.BuildSources(
    join("$BUILD_DIR", "mbedtls"),
    join(mbedtls, "library"),
    src_filter=["-<*>"] + ["+<%s.c>" % name for name in modules],
)
