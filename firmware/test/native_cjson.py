Import("env")

#the host tests parse commands with the same cjson sources as the firmware
from os.path import join

package = env.PioPlatform().get_package_dir("framework-espidf")
cjson = join(package, "components", "json", "cJSON")
env.Append(CPPPATH=[cjson])
env.BuildSources(join("$BUILD_DIR", "cjson"), cjson, src_filter="+<cJSON.c>")
