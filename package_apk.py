"""Package an already-built Android library with the Java receiver."""
from pathlib import Path
import subprocess,shutil,zipfile,xml.etree.ElementTree as ET,os
base=Path(__file__).resolve().parent
repo=base/'LIVI-main'
tools=base/'toolchain'
root=base.parent
native=tools/'native-output/arm64-v8a/liblivi.so'
if not native.is_file():
    raise SystemExit('Native build has not produced liblivi.so')
env=dict(os.environ)

env['PATH']=env['JAVA_HOME']+'/bin:'+env['PATH']
bt=Path(env['BUILD_TOOLS'])
jar=Path(env['ANDROID_HOME'])/'platforms/android-36/android.jar'
stage=tools/'apk'
stage.mkdir(exist_ok=True)
android='http://schemas.android.com/apk/res/android'
ET.register_namespace('android',android)
tree=ET.parse(repo/'android/app/src/main/AndroidManifest.xml')
m=tree.getroot()
m.set('package','dev.fio.livi')
m.set('{'+android+'}versionCode','110101')
m.set('{'+android+'}versionName','11.0.0-univ-test101')
sdk=ET.Element('uses-sdk',{'{'+android+'}minSdkVersion':'28','{'+android+'}targetSdkVersion':'28'})
m.insert(0,sdk)
for permission in list(m.findall('uses-permission')):
    if permission.get('{'+android+'}name') == 'android.permission.SYSTEM_ALERT_WINDOW':
        m.remove(permission)
ET.SubElement(m, 'uses-permission', {'{'+android+'}name':'android.permission.ACCESS_NETWORK_STATE'})
control="dev.fio.livi.NYAN_CONTROL"
ET.SubElement(m,'uses-permission',{'{'+android+'}name':control})
m.insert(1, ET.Element("permission", {"{"+android+"}name":control, "{"+android+"}protectionLevel":"signature"}))
app=m.find('application')
activity=next(x for x in app.findall('activity') if x.get('{'+android+'}name')=='.LiviActivity')
for f in activity.findall("intent-filter"):
    if any(c.get('{'+android+'}name')=='android.intent.category.LAUNCHER' for c in f.findall('category')):
        activity.remove(f)
activity.set('{'+android+'}permission',control)
activity.set('{'+android+'}theme','@style/NyanLaunch')
for screen in ("PhoneJoin","CarHotspotEditor"):
    ET.SubElement(app,'activity',{
        '{'+android+'}name':'dev.fio.livi.'+screen,
        '{'+android+'}permission':control,
        '{'+android+'}exported':'true',
        '{'+android+'}excludeFromRecents':'true',
        '{'+android+'}theme':'@style/NyanLaunch',
    })
app.set('{'+android+'}label','Purragan')
app.set('{'+android+'}allowBackup','false')
app.set('{'+android+'}debuggable','false')
app.set('{'+android+'}manageSpaceActivity','dev.fio.livi.CarNetworkSettings')
ET.SubElement(app,'activity',{
    '{'+android+'}name':'dev.fio.livi.CarNetworkSettings',
    '{'+android+'}exported':'true',
    '{'+android+'}excludeFromRecents':'true',
    '{'+android+'}theme':'@android:style/Theme.Translucent.NoTitleBar',
})
wheel=ET.SubElement(app,'service', {
    '{'+android+'}name':'dev.fio.livi.WheelVolume',
    '{'+android+'}label':'Purragan · Громкость на руле',
    '{'+android+'}exported':'true',
    '{'+android+'}permission':'android.permission.BIND_ACCESSIBILITY_SERVICE',
})
ET.SubElement(ET.SubElement(wheel,'intent-filter'),'action', {
    '{'+android+'}name':'android.accessibilityservice.AccessibilityService'})
ET.SubElement(wheel,'meta-data', {
    '{'+android+'}name':'android.accessibilityservice',
    '{'+android+'}resource':'@xml/wheel_volume'})
(stage/'res/xml').mkdir(parents=True,exist_ok=True)
shutil.copy2(base/'wheel_volume.xml',stage/'res/xml/wheel_volume.xml')
for receiver in app.findall('receiver'):
    receiver.set('{'+android+'}enabled','false')
tree.write(stage/'AndroidManifest.xml',encoding='utf-8',xml_declaration=True)
res=stage/'res/mipmap-xxxhdpi'
res.mkdir(parents=True,exist_ok=True)
shutil.copy2(base/'nyanplay/res/mipmap-xxxhdpi/ic_launcher.png',res/'ic_launcher.png')
drawable=stage/'res/drawable'
drawable.mkdir(parents=True,exist_ok=True)
for asset in ('nyan_settings.xml','nyan_splash.xml','purr_glow.xml','icon.xml'):
    shutil.copy2(base/'nyanplay/res/drawable'/asset,drawable)
(stage/'res/drawable-nodpi').mkdir(exist_ok=True)
for asset in ('purragan_brand.png','purr_wifi.png'):
    shutil.copy2(base/'nyanplay/res/drawable-nodpi'/asset,stage/'res/drawable-nodpi')
(stage/'res/values').mkdir(exist_ok=True)
shutil.copy2(base/'nyanplay/res/values/launch.xml',stage/'res/values/launch.xml')
def run(*args):subprocess.run(list(map(str,args)),check=True,env=env)
run(bt/'aapt2','compile','--dir',stage/'res','-o',stage/'res.zip')
run(bt/'aapt2','link','-I',jar,'--manifest',stage/'AndroidManifest.xml','-o',stage/'unsigned.apk',stage/'res.zip')
# Slint's helper DEX is loaded from the native library.
classes=[p for p in (tools/'java-classes').rglob('*.class') if 'slint' not in p.relative_to(tools/'java-classes').parts]
run('java','-cp',env['ANDROID_D8_JAR'],
    'com.android.tools.r8.D8','--min-api','28','--lib',jar,'--output',tools/'dex',*classes)
with zipfile.ZipFile(stage/'unsigned.apk','a',zipfile.ZIP_DEFLATED) as z:
    z.write(tools/'dex/classes.dex','classes.dex')
    z.write(native,'lib/arm64-v8a/liblivi.so')
    gst=repo/'assets/gstreamer/android-arm64'
    z.write(gst/'lib/libgstreamer_android.so','lib/arm64-v8a/libgstreamer_android.so')
    for p in (gst/'assets').rglob('*'):
        if p.is_file():z.write(p,'assets/'+p.relative_to(gst/'assets').as_posix())
run(bt/'zipalign','-f','4',stage/'unsigned.apk',stage/'aligned.apk')
out=base/'LIVI-UNI-V-test101.apk'
run('java','-jar',bt/'lib/apksigner.jar','sign',
    '--ks',env['SIGN_STORE'],'--ks-pass','file:'+env['SIGN_PASS_FILE'],
    '--out',out,stage/'aligned.apk')
run('java','-jar',bt/'lib/apksigner.jar','verify','--verbose',out)
run(bt/'aapt2','dump','badging',out)
print('Packaged',out)
