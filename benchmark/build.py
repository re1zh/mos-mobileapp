"""Build a signed, non-debuggable profiling variant in an isolated source tree."""
from pathlib import Path
import tempfile
import subprocess as sp
import os
import shutil
import sys
import json

root = Path(__file__).resolve().parent
repo = root.parent
ref = sys.argv[1] if len(sys.argv)>1 else (root/"baseline.txt").read_text().strip()
from revision import revision, package
sha = revision(root, ref)
out = root/"build"/sha
out.mkdir(parents=True,exist_ok=True)
env = os.environ.copy()
env.setdefault("JAVA_HOME","/Applications/Android Studio.app/Contents/jbr/Contents/Home")
env.setdefault("ANDROID_HOME",str(Path.home()/"Library/Android/sdk"))
env.setdefault("ANDROID_USER_HOME",str(root/"build"/"android"))
Path(env["ANDROID_USER_HOME"]).mkdir(exist_ok=True,parents=True)
with tempfile.TemporaryDirectory() as work:
    src=Path(work)
    with sp.Popen(["git","archive","HEAD" if ref=="worktree" else sha,"app","build.gradle.kts","gradle","gradlew","settings.gradle.kts","gradle.properties"],stdout=sp.PIPE,cwd=repo) as archive:
        sp.run(["tar","-xf","-"],stdin=archive.stdout,cwd=src,check=True)
        assert archive.wait()==0
    main=src/"app/src/main"
    if ref=="worktree":
        shutil.rmtree(main)
        shutil.copytree(repo/"app/src/main",main)
        shutil.copyfile(repo/"app/build.gradle.kts",src/"app/build.gradle.kts")
    kt=main/"java/ru/mos/food"
    def change(file,old,new):
        text=file.read_text()
        if text.count(old)!=1:
            raise RuntimeError(f"Check instrumentation for {file.name}: {old}")
        file.write_text(text.replace(old,new))
    gradle=src/"app/build.gradle.kts"
    change(gradle,'applicationId = "ru.mos.food"',f'applicationId = "{package(sha)}"')
    change(gradle,'    buildFeatures {','''    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            isDebuggable = false
        }
    }
    buildFeatures {''')
    change(main/"AndroidManifest.xml",'<application ', '<application android:networkSecurityConfig="@xml/bench_network" ')
    change(main/"AndroidManifest.xml",'<activity ', '<profileable android:shell="true"/>\n        <activity ')
    (main/"res/xml").mkdir(exist_ok=True)
    (main/"res/xml/bench_network.xml").write_text('<network-security-config><domain-config cleartextTrafficPermitted="true"><domain>127.0.0.1</domain></domain-config></network-security-config>')
    shutil.copyfile(root/"Probe.kt",kt/"Probe.kt")
    change(kt/"OnlineRecipes.kt","https://dummyjson.com/recipes","http://127.0.0.1:18761/recipes")
    change(kt/"OnlineRecipes.kt","syncCatalog(getApplication())","""val start = System.nanoTime()
                val count = syncCatalog(getApplication())
                Probe.event("sync", count, (System.nanoTime() - start) / 1e6)""")
    catalog=kt/"CatalogSync.kt"
    if "return CatalogChanges(" in catalog.read_text():
        change(catalog, "        return CatalogChanges(added.size, updated, deleted)", """
        val changes = CatalogChanges(added.size, updated, deleted)
        Probe.event("writes", changes.total, changes.inserted, changes.updated, changes.deleted)
        return changes""")
    else:
        change(kt/"CatalogSync.kt","        clear()\n        insert(rows)",'''        val deleted = clear()
        insert(rows)
        Probe.event("writes", deleted + rows.size)''')
        change(kt/"CatalogSync.kt","abstract suspend fun clear()","abstract suspend fun clear(): Int")
    change(catalog, "        RecipeIssueDatabase.get(context).catalog().replace(entries)", """
        val dao = RecipeIssueDatabase.get(context).catalog()
        val roomStart = System.nanoTime()
        dao.replace(entries)
        Probe.event("room", (System.nanoTime() - roomStart) / 1e6)""")
    activity=kt/"MainActivity.kt"
    change(activity,"super.onCreate(savedInstanceState)", """super.onCreate(savedInstanceState)
        Probe.attach(this)""")
    registration = kt/"CatalogRegistration.kt"
    change(registration if registration.exists() else activity,"CatalogSyncWorker.schedule(applicationContext)", "Probe.schedule(applicationContext)")
    change(activity,'}\n    }\n\n    override fun onStart()', '}\n        Probe.event("created")\n    }\n\n    override fun onStart()')
    diary=kt/"DiaryDb.kt"
    change(diary, 'fun favorites() = readableDatabase', 'fun favorites() = Probe.measure("favoritesRead") { readableDatabase')
    change(diary, '    fun setFavorite(', '    }\n    fun setFavorite(')
    database=kt/"RecipeIssueDatabase.kt"
    change(database, 'instance ?: Room.databaseBuilder(', 'instance ?: Probe.measure("roomBuild") { Room.databaseBuilder(')
    change(database, '}).build().also { instance = it }', '}).addCallback(object : RoomDatabase.Callback() {\n                override fun onOpen(db: SupportSQLiteDatabase) { Probe.event("roomOpen") }\n            }).build().also { instance = it } }')
    change(kt/"OnlineRecipes.kt", "cachedRecipes = recipes", 'Probe.event("flow", recipes.size)\n                    cachedRecipes = recipes')
    change(kt/"OnlineRecipes.kt", "val start = System.nanoTime()", 'Probe.event("refresh")\n                val start = System.nanoTime()')
    change(activity,"    Scaffold(bottomBar",'''    Probe.Controls(nav, online)
    Scaffold(bottomBar''')
    change(activity,'    val filtered = term.isNotEmpty()', '''    SideEffect {
        Probe.list = list
        Probe.search = { query = it }
        Probe.selectOnline = { source = "Онлайн" }
    }
    val filtered = term.isNotEmpty()''')
    change(activity,'    LazyColumn(modifier, state = list', '''    if (filtered) Probe.drawn("search", online.joinToString(",") { it.id.toString() })
    LazyColumn(modifier, state = list''')
    change(activity,'                    Text(total.summary())','''                    Text(total.summary())
                    Probe.drawn("diary", entries.size, total.kcal)''')
    change(activity,'    var count by rememberSaveable(r.id)', '''    SideEffect { Probe.favorite = onFavorite }
    if (favorite) Probe.drawn("favorite")
    var count by rememberSaveable(r.id)''')
    card=kt/"OnlineCatalogScreen.kt"
    change(card,'    bitmap?.let {','''    bitmap?.let {
        if (url.endsWith("/1.webp")) Probe.drawn("image")''')
    change(card,'    val status = if', '''    if (dish.id == 1) Probe.drawn("catalog")
    val status = if''')
    change(card,'            Heading(dish.title)', '''            Heading(dish.title)
            Probe.drawn("detail", dish.id, dish.ingredients.size)''')
    sp.run(["./gradlew","--max-workers=2","-Pkotlin.compiler.execution.strategy=in-process","-Dorg.gradle.jvmargs=-Xmx1280m -XX:MaxMetaspaceSize=768m",*sys.argv[2:],":app:assembleRelease"],cwd=src,env=env,check=True)
    if sha!=revision(root, ref):
        raise RuntimeError("Source changed during build")
    for manifest in (src/"app/build/intermediates/merged_manifests").rglob("AndroidManifest.xml"):
        shutil.copyfile(manifest,out/"merged.xml")
        break
    shutil.copyfile(src/"app/build/outputs/apk/release/app-release.apk",out/"app.apk")
    print(out/"app.apk")
