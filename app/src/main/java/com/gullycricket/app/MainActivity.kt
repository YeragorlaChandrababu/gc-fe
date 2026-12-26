package com.gullycricket.app

import android.os.Bundle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gullycricket.app.data.PublicMatch
import org.json.JSONObject
import com.gullycricket.app.offline.RecoverableMatch

class MainActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        val launch=installSplashScreen()
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null && android.animation.ValueAnimator.areAnimatorsEnabled()){
            launch.setOnExitAnimationListener { screen ->
                val icon=screen.iconView
                val animation=android.animation.ValueAnimator.ofFloat(0f,1f)
                animation.duration=680L
                animation.interpolator=android.view.animation.LinearInterpolator()
                animation.addUpdateListener { frame ->
                    val t=frame.animatedFraction
                    val wave=kotlin.math.sin(t*Math.PI).toFloat()
                    val scale=1f+0.045f*wave
                    icon.scaleX=scale
                    icon.scaleY=scale
                    icon.translationY=-icon.height*0.022f*wave
                    icon.rotation=-9f*kotlin.math.sin(t*2*Math.PI).toFloat()*(1f-t)
                    screen.view.alpha=((1f-t)/0.34f).coerceIn(0f,1f)
                }
                animation.addListener(object:android.animation.AnimatorListenerAdapter(){
                    override fun onAnimationEnd(animation:android.animation.Animator){screen.remove()}
                })
                animation.start()
            }
        }
        val clear = SystemBarStyle.auto(0, 0)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setContent {
            var configured by remember{mutableStateOf(serverOrigin(applicationContext).isNotBlank())}
            if(!configured){
                CricketTheme(remember { getSharedPreferences("appearance", MODE_PRIVATE).getString("deviceTheme", null) ?: "SYSTEM" }){ServerSetup{configured=true}}
                return@setContent
            }
            val vm:CricketViewModel=viewModel()
            val s by vm.state.collectAsStateWithLifecycle()
            CricketTheme(s.theme){CricketApp(vm,s)}
        }
    }
}
@Composable private fun ComponentActivity.CricketTheme(theme:String,content:@Composable ()->Unit) {
    val dark=theme=="DARK" || theme=="DIM" || (theme=="SYSTEM" && isSystemInDarkTheme())
    DisposableEffect(dark) {
        val bars=WindowCompat.getInsetsController(window,window.decorView)
        bars.isAppearanceLightStatusBars= !dark
        bars.isAppearanceLightNavigationBars= !dark
        onDispose { }
    }
    val canvas=if(theme=="DIM") Color(0xFF101717) else Color.Black
    val colors=if(dark) darkColorScheme(
        primary=Color(0xFF76DEB4),onPrimary=Color(0xFF003827),primaryContainer=Color(0xFF105342),onPrimaryContainer=Color(0xFFACF6D8),
        secondary=Color(0xFFA8CBFF),secondaryContainer=Color(0xFF203E5D),onSecondaryContainer=Color(0xFFD1E6FF),
        tertiary=Color(0xFF89D5E2),onTertiary=Color(0xFF00363E),tertiaryContainer=Color(0xFF153F48),onTertiaryContainer=Color(0xFFB9EFF7),
        background=canvas,surface=canvas,surfaceContainerLowest=canvas,surfaceDim=canvas,
        surfaceContainerLow=if(theme=="DIM") Color(0xFF192222) else Color(0xFF101313),surfaceContainer=if(theme=="DIM") Color(0xFF1D2727) else Color(0xFF141818),
        surfaceContainerHigh=Color(0xFF191F20),surfaceContainerHighest=Color(0xFF212929),
        surfaceVariant=Color(0xFF1A2121),onSurface=Color(0xFFE5EEEB),onBackground=Color(0xFFE5EEEB),
        onSurfaceVariant=Color(0xFFB0BFBC),outlineVariant=Color(0xFF323D3B),surfaceTint=Color.Transparent)
    else lightColorScheme(
        primary=Color(0xFF00684E),onPrimary=Color.White,primaryContainer=Color(0xFFC7F4E0),onPrimaryContainer=Color(0xFF003B2B),
        secondary=Color(0xFF285D91),secondaryContainer=Color(0xFFDEEDFF),onSecondaryContainer=Color(0xFF113D69),
        tertiary=Color(0xFF006572),onTertiary=Color.White,tertiaryContainer=Color(0xFFD5F3F7),onTertiaryContainer=Color(0xFF003940),
        background=Color(0xFFF4F8F8),surface=Color(0xFFF4F8F8),onBackground=Color(0xFF102831),surfaceTint=Color.Transparent,surfaceContainer=Color(0xFFECF2F3),
        surfaceContainerLow=Color.White,surfaceContainerHigh=Color(0xFFE4EDEE),surfaceContainerHighest=Color(0xFFE0ECE9),
        surfaceVariant=Color(0xFFEAF1F2),onSurface=Color(0xFF102831),onSurfaceVariant=Color(0xFF465F64),outlineVariant=Color(0xFFD6E3E4))
    MaterialTheme(colorScheme=colors){ Surface(Modifier.fillMaxSize(),color=colors.background){ content() } }
}
private enum class Tab(val label:String) { MATCHES("Matches"),TOURNAMENTS("Events"),CLUBS("Clubs"),ACCOUNT("Account") }
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CricketApp(vm:CricketViewModel,s:CricketState) {
    if(vm.showCommunityRules.value && s.account!=null)CommunityDialog(vm::dismissRules,vm::acceptRules)
    var tab by rememberSaveable{mutableStateOf(Tab.MATCHES)}
    LaunchedEffect(s.matchWorkspace.recovered){if(s.matchWorkspace.recovered)tab=Tab.CLUBS}
    val accountPage=rememberSaveable(s.account?.id){mutableStateOf("Home")}
    var inboxOrigin by rememberSaveable(s.account?.id){mutableStateOf<Tab?>(null)}
    var inboxPage by rememberSaveable(s.account?.id){mutableStateOf("Home")}
    var inboxScore by rememberSaveable(s.account?.id){mutableStateOf<String?>(null)}
    fun leaveInbox(restore:Boolean){
        val origin=inboxOrigin?:return
        inboxOrigin=null
        accountPage.value=inboxPage
        val id=inboxScore
        inboxScore=null
        if(restore){
            tab=origin
            if(id!=null)vm.match(id)
        }
    }
    val restoringAccount=s.restoring && s.account==null
    val authMode=rememberSaveable(s.account?.id){mutableStateOf(AuthMode.LOGIN)}
    val scheduling=rememberSaveable(s.workspace?.org?.id){mutableStateOf(false)}
    val creating=rememberSaveable(s.account?.id){mutableStateOf(false)}
    val w=s.workspace
    val m=s.matchWorkspace
    val t=s.tournamentWorkspace
    val overlay=s.account!=null && (s.photo!=null || s.insights!=null || s.awards!=null)
    val inbox=tab==Tab.ACCOUNT && accountPage.value=="Inbox" && s.account!=null && !overlay && s.detail==null
    val clubsRoot=tab==Tab.CLUBS && w==null && !overlay
    val title=when{
        s.photo!=null && s.account!=null->if(s.photo.path=="users/me/photo")"Profile photo" else s.photo.title
        s.insights!=null && s.account!=null->s.insights.title
        s.awards!=null && s.account!=null->if(s.awards.kind=="matches")"Player of the Match" else "Player of the Tournament"
        s.detail!=null->"Scorecard"
        tab==Tab.MATCHES->"Match centre"
        tab==Tab.TOURNAMENTS->if(s.publicTournamentDetail==null)"Tournaments" else "Tournament details"
        tab==Tab.ACCOUNT->if(restoringAccount)"Account" else if(s.account==null)authMode.value.label else if(accountPage.value=="Home")"Account" else accountPage.value
        w==null->if(creating.value)"Create organization" else "My organizations"
        w.page==WorkspacePage.MATCHES->when{
            scheduling.value->if(m.detail!=null)"Edit match" else "Schedule match"
            m.scoringOpen->"Score match"
            m.lineupTeam!=null->"Playing lineup"
            m.detail!=null->"Match details"
            else->"Matches"
        }
        w.page==WorkspacePage.TOURNAMENTS && t.attempts!=null->"Fixture history"
        w.page==WorkspacePage.TOURNAMENTS && t.detail!=null->"Tournament details"
        else->w.page.title
    }
    val goBack:(()->Unit)?=when{
        s.photo!=null->vm::closePhoto
        s.insights!=null->vm::closeInsights
        s.awards!=null->vm::closeAwards
        s.detail!=null->vm::closeDetail
        tab==Tab.TOURNAMENTS && s.publicTournamentDetail!=null->vm::closePublicTournament
        inbox && inboxOrigin!=null->({leaveInbox(true)})
        tab==Tab.ACCOUNT && s.account!=null && accountPage.value!="Home"->({accountPage.value="Home"})
        tab==Tab.CLUBS && w?.page==WorkspacePage.MATCHES && scheduling.value->({scheduling.value=false})
        tab==Tab.CLUBS && w?.page==WorkspacePage.MATCHES->vm::matchBack
        tab==Tab.CLUBS && w?.page==WorkspacePage.TOURNAMENTS->vm::tournamentBack
        tab==Tab.CLUBS && w!=null->vm::workspaceBack
        clubsRoot && creating.value->({creating.value=false})
        else->null
    }
    BackHandler(enabled=goBack!=null && !s.busy){goBack?.invoke()}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle,s.account?.id,s.restoring){
        if(s.account!=null && !s.restoring)lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            while(true){vm.notificationCount();kotlinx.coroutines.delay(180000)}
        }
    }
    val liveList=tab==Tab.MATCHES && s.filter=="LIVE" && s.detail==null && !s.restoring
    LaunchedEffect(lifecycle,liveList){
        if(liveList)lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){vm.watchLiveList()}
    }
    LaunchedEffect(lifecycle,tab,s.restoring,s.account?.id,s.busy,s.filter,s.detail!=null){
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            while(true){
                vm.visible(tab.name)
                kotlinx.coroutines.delay(if(tab==Tab.MATCHES && s.filter=="LIVE" && s.detail==null)5500L else 30000L)
            }
        }
    }
    val snack=remember{SnackbarHostState()}
    LaunchedEffect(s.message,s.error){val text=s.error?:s.message;if(text!=null){snack.showSnackbar(text,withDismissAction=true,duration=if(s.error!=null)SnackbarDuration.Long else SnackbarDuration.Short);vm.dismiss()}}
    val accountPages=key(s.account?.id){androidx.compose.runtime.saveable.rememberSaveableStateHolder()}
    Scaffold(modifier=Modifier.imePadding(),topBar={
        TopAppBar(
            navigationIcon={
                if(goBack!=null)IconButton(onClick=goBack,enabled=!s.busy){Icon(Icons.Default.ArrowBack,"Back")}
                else Box(Modifier.padding(start=16.dp,end=4.dp)){
                    if(tab==Tab.ACCOUNT)Icon(Icons.Default.Person,null)
                    else Mark(when(tab){Tab.TOURNAMENTS->R.drawable.gc_trophy;Tab.CLUBS->R.drawable.gc_club;else->R.drawable.gc_cricket})
                }
            },
            colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surface,
                scrolledContainerColor=MaterialTheme.colorScheme.surface,
                navigationIconContentColor=MaterialTheme.colorScheme.primary),
            actions={
                if(clubsRoot && s.account!=null && s.organizations.isNotEmpty() && !creating.value){
                    IconButton(onClick={creating.value=true}){Icon(Icons.Default.Add,"Create organization")}
                }
                if(inbox){
                    IconToggleButton(checked=s.extras.unreadOnly,onCheckedChange={vm.showAccountPage("Inbox",0,it)},enabled=!s.busy){
                        Icon(if(s.extras.unreadOnly)Icons.Default.Email else Icons.Default.List,
                            if(s.extras.unreadOnly)"Show all messages" else "Show unread only")
                    }
                    IconButton(onClick={vm.readNotification(null)},enabled=!s.busy && s.extras.unread>0){Icon(Icons.Default.Done,"Mark all read")}
                }
                if(s.account!=null && !overlay && !inbox){
                    IconButton(onClick={
                        if(inboxOrigin==null){
                            inboxOrigin=tab
                            inboxPage=accountPage.value
                            inboxScore=s.detail?.optJSONObject("match")?.optString("id")
                        }
                        vm.closeDetail();accountPage.value="Inbox";tab=Tab.ACCOUNT
                    }){
                        BadgedBox(badge={if(s.extras.unread>0)Badge{Text(if(s.extras.unread>99)"99+" else s.extras.unread.toString())}}){
                            Icon(Icons.Default.Notifications,"Inbox, ${s.extras.unread} unread")
                        }
                    }
                }
                if(BuildConfig.DEBUG)DiagnosticsButton()
            },
            title={Text(title,style=MaterialTheme.typography.titleLarge,maxLines=2,
                overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)})
    },snackbarHost={SnackbarHost(snack)},bottomBar={
        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
            if(tab==Tab.CLUBS && s.account!=null && s.drafts.isNotEmpty())PendingClubs(vm,s)
            androidx.compose.animation.AnimatedVisibility(visible=s.offline || (s.offlineIdentity && !s.restoring)){
                Surface(Modifier.padding(vertical=6.dp),shape=androidx.compose.foundation.shape.CircleShape,
                    color=MaterialTheme.colorScheme.tertiaryContainer){
                    Text("Offline · Showing saved data",Modifier.padding(horizontal=16.dp,vertical=7.dp),style=MaterialTheme.typography.labelMedium)
                }
            }
        val keyboard=WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
        if(!(tab==Tab.MATCHES && s.detail==null) && !keyboard && !overlay && !s.restoring && s.account!=null && !(tab==Tab.CLUBS && (m.scoringOpen || m.lineupTeam!=null || scheduling.value))){
            val live=s.recoverable.firstOrNull{!it.snapshot.blocked && it.context.localScore?.status in setOf("IN_PROGRESS","INNINGS_BREAK")}
            if(live!=null)ResumeTile(live,true,!s.busy){
                leaveInbox(false);tab=Tab.CLUBS
                vm.resumeCachedMatch(live.snapshot.matchId)
            }
        }
        if(!keyboard)NavigationBar(tonalElevation=0.dp,containerColor=MaterialTheme.colorScheme.surface) {
            Tab.entries.forEach{t->
                NavigationBarItem(selected=tab==t,onClick={
                    if(tab!=t || inboxOrigin!=null){leaveInbox(false);vm.closeDetail();tab=t}
                },icon={when(t){
                    Tab.MATCHES->Mark(R.drawable.gc_cricket,selected=tab==t)
                    Tab.TOURNAMENTS->Mark(R.drawable.gc_trophy,selected=tab==t)
                    Tab.CLUBS->Mark(R.drawable.gc_club,selected=tab==t)
                    Tab.ACCOUNT->Icon(Icons.Default.Person,null)
                }},colors=NavigationBarItemDefaults.colors(indicatorColor=MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor=MaterialTheme.colorScheme.onPrimaryContainer,selectedTextColor=MaterialTheme.colorScheme.primary),label={Text(t.label)})
            }
        }
        }
    }){insets->
        Box(Modifier.fillMaxSize().padding(insets),contentAlignment=Alignment.TopCenter){
        Column(Modifier.widthIn(max=760.dp).fillMaxSize()){
            if(s.photo!=null && s.account!=null){PhotoScreen(vm,s);return@Column}
            if(s.insights!=null && s.account!=null){InsightsScreen(vm,s);return@Column}
            if(s.awards!=null && s.account!=null){AwardsScreen(vm,s);return@Column}
            val screenKey=when(tab){
                Tab.MATCHES->"matches-"+s.filter
                Tab.TOURNAMENTS->"events-"+(s.publicTournamentDetail?.optJSONObject("tournament")?.optString("id")?:"list")
                Tab.CLUBS->"clubs-"+(s.workspace?.let{workspacePath(it)}?:"home")
                Tab.ACCOUNT->"account"
            }+if(s.detail!=null)"-score-"+s.detail.optJSONObject("match")?.optString("id") else ""
            val entry=remember(screenKey){androidx.compose.animation.core.Animatable(0f)}
            LaunchedEffect(entry){entry.animateTo(1f,androidx.compose.animation.core.tween(150))}
            Box(Modifier.fillMaxSize().graphicsLayer{
                alpha=0.78f+0.22f*entry.value
                translationY=6.dp.toPx()*(1f-entry.value)
            }){
            accountPages.SaveableStateProvider(screenKey){
            when(tab){
                Tab.MATCHES->Matches(vm,s){vm.closeDetail();tab=Tab.CLUBS}
                Tab.TOURNAMENTS->Tournaments(vm,s)
                Tab.CLUBS->Clubs(vm,s,creating,scheduling){tab=Tab.ACCOUNT}
                Tab.ACCOUNT->when {
                    restoringAccount -> ListPlaceholder()
                    s.account==null -> AuthScreen(vm,s.busy,s.saving!=null,authMode,s.theme)
                    else -> AccountManagementScreen(vm,s,accountPage){leaveInbox(false);tab=Tab.CLUBS}
                }
            }
                }
            }
        }
        }
    }
}
@Composable private fun MatchCard(m:PublicMatch,enabled:Boolean,onClick:()->Unit) {
    OutlinedCard(onClick=onClick,enabled=enabled,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(formatLabel(m.format)+(if(m.overs>0)" · ${m.overs} overs" else ""),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                StatusTag(m.status)
            }
            TeamScoreLine(m.home,m.homeScore)
            TeamScoreLine(m.away,m.awayScore,true)
            MatchMessage(m.status,resultLabel(m.result),tossText(m.tossWinner,m.tossDecision),m.scheduledStart)
            Text(listOf(m.venue,activityTime(m.scheduledStart)).filter{it.isNotBlank()}.joinToString(" · "),
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable private fun Matches(vm:CricketViewModel,s:CricketState,showClub:()->Unit) {
    val detail=s.detail
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val publicId=detail?.optJSONObject("match")?.optString("id")
    LaunchedEffect(lifecycle,publicId,publicScoreDelay(detail?.optJSONObject("match")?.optString("status"))==0L){if(!publicId.isNullOrBlank())lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){vm.watchPublicScore(publicId)}}
    if(detail!=null){
        val club by produceState<String?>(null,publicId,s.account?.id,s.organizations){
            value=publicId?.let{vm.linkedClub(it)}
        }
        ScoreDetail(detail,{vm.closeDetail()},if(s.account!=null && !s.busy){{vm.followMatch(detail.getJSONObject("match").getString("id"),true)}} else null,
            club?.let{org->{vm.openMemberMatch(org,detail.getJSONObject("match").getString("id"),showClub)}},s.refreshing,vm::refreshPublicScore)
        return
    }
    var query by rememberSaveable(s.filter){mutableStateOf("")}
    val results=remember(s.matches,query){s.matches.filter{matchesQuery(query,it.home,it.away,it.venue,it.format)}}
    RefreshList(s.refreshing,vm::refreshMatches){
        if(s.account!=null)items(s.recoverable,key={"resume-"+it.snapshot.matchId}){entry->
            ResumeTile(entry,false,!s.busy && !s.restoring){vm.resumeCachedMatch(entry.snapshot.matchId)}
        }
        item{Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            listOf("LIVE" to "Live","UPCOMING" to "Upcoming","RESULTS" to "Results").forEach{(key,label)->
                FilterChip(selected=s.filter==key,onClick={vm.selectFilter(key)},enabled=!s.busy && !s.restoring,label={Text(label)})
            }
        }}
        if(s.matches.size>4 || query.isNotEmpty())item{LocalSearch(query,"Team or venue"){query=it}}
        if(s.filter !in s.loadedLists && (s.restoring || s.refreshing))item{ListPlaceholder()}
        else if(s.filter !in s.loadedLists && s.offline)item{EmptyNotice("Connect to load these matches for the first time.",R.drawable.gc_cricket)}
        else if(s.matches.isEmpty())item{EmptyNotice(when(s.filter){"LIVE"->"No live matches right now.";"UPCOMING"->"No upcoming matches." ;else->"No results yet."},R.drawable.gc_cricket)}
        else if(results.isEmpty())item{ClearSearch{query=""}}
        items(results,key={it.id}){m->
            val finished=m.status in setOf("COMPLETED","CORRECTED_FINALIZED","AWAITING_RESULT_APPROVAL")
            if((finished && (m.result==null || m.homeScore.isNullOrBlank() || m.awayScore.isNullOrBlank())) ||
                (m.status in setOf("IN_PROGRESS","INNINGS_BREAK","SUSPENDED") && m.homeScore.isNullOrBlank() && m.awayScore.isNullOrBlank()))
                LaunchedEffect(m.id,m.revision,s.offline){vm.recoverPublicScore(m)}
            MatchCard(m,!s.busy){vm.match(m.id)}
        }
    }
}
@Composable internal fun ScoreDetail(o:JSONObject,back:()->Unit,follow:(()->Unit)?=null,openClub:(()->Unit)?=null,refreshing:Boolean=false,refresh:(()->Unit)?=null) {
    val match=o.optJSONObject("match")
    val innings=o.optJSONArray("innings")
    val sides=o.reportRows("innings")
    val named=match?.optBoolean("publicPlayerNames")==true
    var focus by remember(match?.optString("id"),named){mutableStateOf<String?>(null)}
    if(named)focus?.let { label ->
        val bat=sides.firstNotNullOfOrNull{it.optJSONObject("batting")?.optJSONObject(label)}
        val bowl=sides.firstNotNullOfOrNull{it.optJSONObject("bowling")?.optJSONObject(label)}
        val stats=o.optJSONObject("playerStats")?.optJSONObject(label)
        if(bat!=null || bowl!=null)AlertDialog(onDismissRequest={focus=null},title={Text(label)},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("This match",style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.primary)
                bat?.let{Text("Batting   "+it.optInt("runs")+" ("+it.optInt("balls")+")   ·   "+it.optInt("fours")+" fours   ·   "+it.optInt("sixes")+" sixes")}
                bowl?.let{Text("Bowling   "+it.optInt("wickets")+"/"+it.optInt("runs")+"   ·   "+oversText(it.optInt("balls"))+" overs")}
                HorizontalDivider()
                Text("Public club career",style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.primary)
                if(stats!=null){
                    Text(stats.optInt("matches").toString()+" matches   ·   "+stats.optInt("runs")+" runs   ·   "+stats.optInt("wickets")+" wickets")
                    Text("Batting   "+stats.optInt("balls")+" balls   ·   "+stats.optInt("fours")+" fours   ·   "+stats.optInt("sixes")+" sixes")
                    Text("Bowling   "+oversText(stats.optInt("deliveries"))+" overs   ·   "+stats.optInt("conceded")+" conceded")
                }else Text("No published career totals yet.")
                Text("Includes completed public matches with player names visible.",style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={TextButton(onClick={focus=null}){Text("Close")}})
    }
    var picked by rememberSaveable(match?.optString("id")){mutableStateOf(0)}
    val selected=sides.firstOrNull{it.optInt("number")==picked} ?: sides.lastOrNull()
    RefreshList(refreshing,refresh,Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(match!=null)item{
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(listOf(formatLabel(match.optString("format")),match.optString("venue")).filter{it.isNotBlank()}.joinToString(" · "),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                        StatusTag(match.optString("status"))
                        if(follow!=null)IconButton(onClick=follow){Icon(Icons.Default.Star,"Follow this match")}
                    }
                    ScorePanel(true){
                    TeamScoreLine(match.optString("home"),match.optString("homeScore"))
                    TeamScoreLine(match.optString("away"),match.optString("awayScore"),true)
                    }
                    PitchSummary(match)
                    MatchMessage(match.optString("status"),resultLabel(o.optJSONObject("result")?:match.optJSONObject("result")),tossText(match.optString("tossWinner"),match.optString("tossDecision")),match.optString("scheduledStart"))
                    Text(activityTime(match.optString("scheduledStart")),style=MaterialTheme.typography.bodySmall)
                    if(match.has("publicPlayerNames") && !match.optBoolean("publicPlayerNames"))Text("Player names hidden by the club.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(openClub!=null)OutlinedButton(onClick=openClub,modifier=Modifier.fillMaxWidth()){Text("Club scorecard · Players and commentary")}
                }
            }
        }
        if(innings!=null && innings.length()>1)item{
            val first=innings.getJSONObject(0)
            val chase=innings.getJSONObject(1)
            val target=chase.optInt("target",first.optInt("runs")+1)
            val runs=chase.optInt("runs")
            val left=((match?.optInt("overs")?:0)*6-chase.optInt("legalBalls")).coerceAtLeast(0)
            Text(chase.optString("battingTeam")+" · Target "+target,style=MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(progress={ (runs.toFloat()/target.coerceAtLeast(1)).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
            Text(when{
                runs>=target->"Target reached in "+oversText(chase.optInt("legalBalls"))+" overs"
                runs==target-1 && (chase.optBoolean("complete") || left==0)->"Scores level"
                chase.optBoolean("complete") || left==0->"$runs scored · "+(target-1-runs)+" behind "+first.optString("battingTeam")
                else->chaseRequirement(target-runs,left)
            },style=MaterialTheme.typography.bodySmall)
        }
        if(innings==null || innings.length()==0)item{Text("Waiting for the first innings.")}
        if(sides.isNotEmpty())item{
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                sides.forEach{side->
                    FilterChip(selected=selected===side,modifier=Modifier.weight(1f),
                        onClick={picked=side.getInt("number")},
                        label={Column(Modifier.padding(vertical=5.dp)){
                            Text(side.optString("battingTeam"),maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(side.optInt("runs").toString()+"/"+side.optInt("wickets")+" ("+oversText(side.optInt("legalBalls"))+")",
                                style=MaterialTheme.typography.labelMedium)
                        }})
                }
            }
        }
        if(selected!=null)item(key="innings-"+selected.optInt("number")){
            val a=selected
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                val labels=remember(a,named){
                    publicFigureLabels(named,listOf("batting","bowling").flatMap{key->
                        a.optJSONObject(key)?.keys()?.asSequence()?.toList().orEmpty()
                    })
                }
                if(labels.isNotEmpty())Text("Tap a player for match and career stats",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                InningsScorecard(a,a.optString("battingTeam"),match?.optInt("overs")?:0,labels,
                    onPlayer=if(named)({label:String->if(label in labels)focus=label}) else null)
                o.reportRows("breakdown").firstOrNull{it.optInt("number")==a.optInt("number")}?.let{PublicBreakdown(it)}
            }
        }

    }
}
@Composable private fun Tournaments(vm:CricketViewModel,s:CricketState){
    val d=s.publicTournamentDetail
    val match=s.detail
    if(d!=null && match!=null){
        BackHandler(enabled=!s.busy,onBack=vm::closeDetail)
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        val id=match.optJSONObject("match")?.optString("id")
        LaunchedEffect(lifecycle,id,publicScoreDelay(match.optJSONObject("match")?.optString("status"))==0L){if(!id.isNullOrBlank())lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){vm.watchPublicScore(id)}}
        ScoreDetail(match,vm::closeDetail,if(s.account!=null && !s.busy && !id.isNullOrBlank()){{vm.followMatch(requireNotNull(id),true)}} else null,refreshing=s.refreshing,refresh=vm::refreshPublicScore)
        return
    }
    if(d!=null){
        val id=d.getJSONObject("tournament").getString("id")
        PublicTournamentDetail(d,vm::closePublicTournament,{offset->vm.publicTournament(id,offset)},s.busy,s.refreshing,vm::match)
        return
    }
    var query by rememberSaveable{mutableStateOf("")}
    val events=remember(s.publicTournaments,query){s.publicTournaments.filter{matchesQuery(query,it.optString("name"),it.optString("season"),it.optString("format"),human(it.optString("status")))}}
    RefreshList(s.refreshing,vm::tournaments){
        if(s.publicTournaments.size>4 || query.isNotEmpty())item{LocalSearch(query,"Tournament, season or status"){query=it}}
        if("TOURNAMENTS" !in s.loadedLists && s.refreshing)item{ListPlaceholder()}
        else if("TOURNAMENTS" !in s.loadedLists && s.offline)item{EmptyNotice("Connect to load tournaments for the first time.",R.drawable.gc_trophy)}
        else if(s.publicTournaments.isEmpty())item{EmptyNotice("No published tournaments yet.",R.drawable.gc_trophy)}
        else if(events.isEmpty())item{ClearSearch{query=""}}
        items(events,key={it.getString("id")}){t->OutlinedCard(onClick={vm.publicTournament(t.getString("id"))},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(t.optString("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                StatusTag(t.optString("status"))
            }
            Text(listOf(t.optString("season"),formatLabel(t.optString("format")),human(t.optString("competition_type"))).joinToString(" · "),
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }}}
    }
}
@Composable private fun Clubs(vm:CricketViewModel,s:CricketState,createOrg:MutableState<Boolean>,scheduling:MutableState<Boolean>,signIn:()->Unit){
    if(s.account!=null && s.workspace!=null){WorkspaceScreen(vm,s,scheduling);return}
    var name by rememberSaveable{mutableStateOf("")}
    var kind by rememberSaveable{mutableStateOf("CLUB")}
    val creating by createOrg
    var query by rememberSaveable{mutableStateOf("")}
    val clubs=remember(s.organizations,query){s.organizations.filter{matchesQuery(query,it.name,it.description,it.kind,it.role)}}
    RefreshList(s.refreshing,if(s.account!=null)vm::refreshAccount else null,contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(s.account==null)item{Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
            Text("Sign in to create organizations, manage teams and score matches.")
            Button(onClick=signIn){Text("Sign in or register")}
        }}} else {
            if(creating || s.organizations.isEmpty()){
            item{Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        if(!creating)Heading("Create organization",emblem=R.drawable.gc_club)
                        CompactField(name,{name=it},"Organization name")
                        Choice("Organization type",kind,listOf("CLUB","ACADEMY","ASSOCIATION","CORPORATE","LOCAL_GROUP","ORGANIZER","INDEPENDENT_TEAM").map{it to human(it)}){kind=it}
                        Button(onClick={vm.createOrganization(name,kind)},modifier=Modifier.fillMaxWidth(),enabled=!s.busy && name.isNotBlank() && name.length<=120){
                            if(s.saving=="createOrganization")SmallProgress()
                            Text("Create organization")
                        }
                    }
                }}
            }
            if(s.organizations.size>4 || query.isNotEmpty())item{LocalSearch(query,"Organization or role"){query=it}}
            if(clubs.isEmpty() && s.organizations.isNotEmpty())item{ClearSearch{query=""}}
            items(clubs,key={it.id}){o->
                var editing by remember(o.id){mutableStateOf(false)}
                if(editing)ClubEditor(vm,o,s.busy){editing=false}
                Card(onClick={vm.openOrganization(o)},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),
                    colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
                    Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.primaryContainer){
                            Box(Modifier.size(42.dp),contentAlignment=Alignment.Center){Mark(R.drawable.gc_club)}
                        }
                        Column(Modifier.weight(1f)){
                            Text(o.name,style=MaterialTheme.typography.titleMedium)
                            if(o.description.isNotBlank())Text(o.description,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                            Text(human(o.kind),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusTag(o.role)
                        if(o.role in setOf("OWNER","ADMIN"))IconButton(enabled=!s.busy,onClick={editing=true}){Icon(Icons.Default.Edit,"Edit "+o.name)}
                        else Icon(Icons.Default.KeyboardArrowRight,"Open organization")
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=4.dp)){
                        for(destination in listOf(WorkspacePage.MATCHES,WorkspacePage.TEAMS,WorkspacePage.VENUES,WorkspacePage.TOURNAMENTS)){
                            TextButton(enabled=!s.busy,onClick={vm.openOrganization(o,destination)}){Text(destination.title)}
                        }
                    }
                }
            }
        }
    }
}
private enum class AuthMode(val label:String){LOGIN("Sign in"),REGISTER("Register"),VERIFY("Verify email"),RESEND("Resend verification"),FORGOT("Forgot password"),RESET("Reset password")}
@Composable private fun AuthScreen(vm:CricketViewModel,busy:Boolean,saving:Boolean,authMode:MutableState<AuthMode>,theme:String){
    var mode by authMode
    var terms by rememberSaveable{mutableStateOf(false)}
    var readTerms by remember{mutableStateOf(false)}
    if(readTerms)CommunityDialog({readTerms=false},{terms=true;readTerms=false})
    var identifier by remember{mutableStateOf("")};var name by remember{mutableStateOf("")}
    var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")}
    var token by remember{mutableStateOf("")}
    fun switch(next:AuthMode){mode=next;password="";token=""}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(mode==AuthMode.LOGIN || mode==AuthMode.REGISTER)item{BrandIdentity()}
        if(mode in setOf(AuthMode.LOGIN,AuthMode.REGISTER))item{OutlinedTextField(identifier,{identifier=it},label={Text(if(mode==AuthMode.LOGIN)"Username or email" else "Username")},singleLine=true,modifier=Modifier.fillMaxWidth())}
        if(mode==AuthMode.REGISTER)item{OutlinedTextField(name,{name=it},label={Text("Display name")},singleLine=true,modifier=Modifier.fillMaxWidth())}
        if(mode in setOf(AuthMode.REGISTER,AuthMode.RESEND,AuthMode.FORGOT))item{OutlinedTextField(email,{email=it},label={Text("Email address")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email),modifier=Modifier.fillMaxWidth())}
        if(mode in setOf(AuthMode.VERIFY,AuthMode.RESET))item{OutlinedTextField(token,{token=it},label={Text("Email code")},singleLine=true,modifier=Modifier.fillMaxWidth())}
        if(mode in setOf(AuthMode.LOGIN,AuthMode.REGISTER,AuthMode.RESET))item{OutlinedTextField(password,{password=it},label={Text("Password")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),singleLine=true,modifier=Modifier.fillMaxWidth(),supportingText={if(mode!=AuthMode.LOGIN)Text("12–128 characters")})}
        if(mode==AuthMode.REGISTER)item{
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(terms,{if(it)readTerms=true else terms=false})
                TextButton(onClick={readTerms=true}){Text("I agree to the community rules and privacy notice")}
            }
        }
        item{
            val hint=when {
                mode==AuthMode.REGISTER && !identifier.matches(Regex("[A-Za-z0-9_]{3,64}")) -> "Use 3–64 letters, numbers or underscores for your username."
                mode==AuthMode.REGISTER && name.trim().length !in 1..120 -> "Enter a display name of up to 120 characters."
                mode in setOf(AuthMode.REGISTER,AuthMode.RESEND,AuthMode.FORGOT) &&
                    (email.trim().length>254 || !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) -> "Enter a valid email address."
                mode in setOf(AuthMode.RESET,AuthMode.VERIFY) && token.trim().length!=43 -> "Paste the complete 43-character code from your email."
                else -> null
            }
            if(hint!=null)Text(hint,style=MaterialTheme.typography.bodySmall)
            val valid=hint==null && when(mode){
                AuthMode.LOGIN->identifier.isNotBlank() && password.isNotEmpty()
                AuthMode.REGISTER->terms && identifier.matches(Regex("[A-Za-z0-9_]{3,64}")) && email.isNotBlank() && name.isNotBlank() && password.length in 12..128
                AuthMode.VERIFY->token.trim().length==43
                AuthMode.RESEND,AuthMode.FORGOT->email.isNotBlank()
                AuthMode.RESET->token.trim().length==43 && password.length in 12..128
            }
            Button(onClick={
                when(mode){AuthMode.LOGIN->vm.login(identifier,password);AuthMode.REGISTER->vm.register(identifier,email.trim(),name.trim(),password);AuthMode.VERIFY->vm.verify(token);AuthMode.RESEND->vm.emailAction("resend-verification",email.trim());AuthMode.FORGOT->vm.emailAction("forgot-password",email.trim());AuthMode.RESET->vm.reset(token,password)}
                password="";token=""
            },enabled=!busy && valid,modifier=Modifier.fillMaxWidth()){if(saving)SmallProgress();Text(mode.label)}
        }
        if(mode==AuthMode.LOGIN)item{ThemeChooser(theme,vm::theme)}
        item{Actions{AuthMode.entries.filter{it!=mode}.forEach{m->TextButton(onClick={switch(m)},enabled=!busy){Text(m.label)}}}}
    }
}

@Composable internal fun SmallProgress(){
    CircularProgressIndicator(modifier=Modifier.padding(end=8.dp).size(16.dp),strokeWidth=2.dp,color=LocalContentColor.current)
}

@Composable internal fun ListPlaceholder(){
    var show by remember{mutableStateOf(false)}
    LaunchedEffect(Unit){kotlinx.coroutines.delay(180);show=true}
    if(show)Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        repeat(3){
            Surface(Modifier.fillMaxWidth().height(58.dp),shape=MaterialTheme.shapes.medium,
                color=MaterialTheme.colorScheme.surfaceContainerHigh){}
        }
    }
}

@Composable private fun ResumeTile(entry:RecoverableMatch,compact:Boolean,enabled:Boolean,resume:()->Unit){
    val detail=entry.context.detail?:return
    val local=entry.context.localScore
    val inn=local?.innings
    fun team(key:String)=entry.context.teams.firstOrNull{it.optString("id")==key}?.optString("name")?:"Team"
    val match=team(detail.optString("home_team_id"))+" vs "+team(detail.optString("away_team_id"))
    val score=if(inn==null)human(local?.status?:detail.optString("status")) else team(inn.battingTeam.toString())+"  "+inn.runs+"/"+inn.wickets+"  ("+oversText(inn.legalBalls)+")"
    val sync=when{entry.snapshot.blocked->"Sync conflict";entry.pending>0->entry.pending.toString()+" pending";else->"Saved"}
    Surface(onClick=resume,enabled=enabled,modifier=Modifier.fillMaxWidth(),
        shape=if(compact)androidx.compose.ui.graphics.RectangleShape else MaterialTheme.shapes.large,
        color=if(compact)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer){
        Row(Modifier.padding(horizontal=12.dp,vertical=if(compact)6.dp else 12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f)){
                Text(match,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,style=if(compact)MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
                Text(score,style=if(compact)MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if(!compact)Text(entry.org.name+" · "+sync,style=MaterialTheme.typography.bodySmall)
            }
            Text(if(entry.snapshot.blocked)"Review" else "Resume",style=MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.KeyboardArrowRight,"Resume scoring")
        }
    }
}

@Composable internal fun LocalSearch(value:String,label:String,change:(String)->Unit){
    OutlinedTextField(value=value,onValueChange=change,singleLine=true,modifier=Modifier.fillMaxWidth(),
        shape=MaterialTheme.shapes.large,leadingIcon={Icon(Icons.Default.Search,null)},
        placeholder={Text(label,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)},
        trailingIcon={if(value.isNotEmpty())IconButton(onClick={change("")}){Icon(Icons.Default.Close,"Clear search")}})
}
@Composable internal fun ClearSearch(clear:()->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("No matching results",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        TextButton(onClick=clear){Text("Clear search")}
    }
}

internal fun publicFigureLabels(named:Boolean,keys:List<String>):Map<String,String> {
    if(!named)return emptyMap()
    return keys.filter{it.isNotBlank() && !it.matches(Regex("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))}.associateWith{it}
}
