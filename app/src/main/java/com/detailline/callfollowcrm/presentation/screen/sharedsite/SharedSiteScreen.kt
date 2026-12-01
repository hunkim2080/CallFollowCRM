package com.detailline.callfollowcrm.presentation.screen.sharedsite

import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import com.detailline.callfollowcrm.presentation.screen.customer.rememberSitePhotoPickerLaunch
import com.detailline.callfollowcrm.presentation.theme.AppTheme
import com.detailline.callfollowcrm.presentation.theme.AppType
import com.detailline.callfollowcrm.presentation.theme.LightColors
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.ClickableText
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.detailline.callfollowcrm.ai.SharedSiteRepository
import com.detailline.callfollowcrm.data.repository.CollabPhotoUploadManager
import com.detailline.callfollowcrm.domain.collab.CollabPartnerGroups
import com.detailline.callfollowcrm.presentation.component.CollabCommentSection
import com.detailline.callfollowcrm.ai.siteDisplayName
import com.detailline.callfollowcrm.presentation.theme.TossDivider
import com.detailline.callfollowcrm.presentation.theme.TossGrayBg
import com.detailline.callfollowcrm.presentation.theme.TossTextPrimary
import com.detailline.callfollowcrm.presentation.theme.TossTextSecondary
import com.detailline.callfollowcrm.presentation.theme.TossTextTertiary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.detailline.callfollowcrm.presentation.util.keyboardPadding
import com.detailline.callfollowcrm.util.PhoneKey
import com.detailline.callfollowcrm.presentation.theme.AppShape
import com.detailline.callfollowcrm.util.DateTimeUtils


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedSiteScreen(
    viewModel: SharedSiteViewModel,
    onBack: () -> Unit,
    /** 공유 링크(App Link)로 들어왔을 때 그 현장 상세를 자동으로 연다. */
    initialShareId: String? = null,
    /** "shared" 면 "내가 공유한 현장" 탭부터 연다(협업 수락/진행 알림 탭). 기본은 받은 현장. (2026-06-20 사장님) */
    initialTab: String? = null,
    /** 새 댓글 알림으로 들어왔을 때 그 현장 상세를 열고 **현장 한마디(댓글)로 바로 스크롤**. (2026-11-24 사장님) */
    focusComment: Boolean = false
) {
    val sites by viewModel.sites.collectAsState()
    // 🤝 내 시공 일정 — 협업 요청 카드가 「그날 되나?」를 말하는 데 쓴다. (2026-09-30 사장님)
    val myJobs by viewModel.myJobs.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val loadedOnce by viewModel.loadedOnce.collectAsState()
    val toast by viewModel.toast.collectAsState()
    val photos by viewModel.photos.collectAsState()
    val pendingPhotos by viewModel.pendingPhotos.collectAsState()   // 올리는 중 썸네일(스피너) — 앱 수명 매니저가 들고 있음
    val comments by viewModel.comments.collectAsState()
    val commentBusy by viewModel.commentBusy.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fullscreenPhoto by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pendingUploadShareId by remember { mutableStateOf("") }
    var showPhotoPicker by remember { mutableStateOf(false) }  // 사진 선택 — 날짜 필터 선택창(SitePhotoDatePicker)
    // 증거사진 선택 → base64 변환(IO) → 업로드. 여러 장 한 번에. 선택창/시스템 폴백이 같은 업로드로 들어온다.
    //   인코딩+업로드 루프 전부 viewModelScope 로 — 화면을 나가도 끝까지 올라간다. (2026-11-03 사장님 "나가니까 업로드 안 됨")
    //   encode 는 Context 가 필요 → applicationContext 를 잡은 람다로 넘긴다(화면 수명과 무관).
    val appCtx = context.applicationContext
    val uploadPickedPhotos: (List<Uri>) -> Unit = { uris ->
        val sid = pendingUploadShareId
        if (uris.isNotEmpty() && sid.isNotBlank()) {
            viewModel.uploadPhotos(sid, uris) { uri ->
                com.detailline.callfollowcrm.util.ImageEncoder.uriToJpegBase64(appCtx, uri)
            }
        }
    }
    //   2026-07-06 사장님: 시스템 Photo Picker 전환 때 여기만 단일(PickVisualMedia)로 들어가 "한 장씩" 회귀 → 다중으로 복구.
    //   2026-11-22 사장님: 「기존 현장사진처럼 그 날짜 사진만」 → SitePhotoDatePicker 로. 이건 권한 거부 시 폴백.
    val photoPicker = rememberLauncherForActivityResult(
        // 2026-08-24 사장님: 협업 사장님이 한 번에 올리는 증거사진 10 → 20장.
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris -> uploadPickedPhotos(uris) }
    val accountPrompt = "입금받을 계좌를 먼저 등록해주세요. 더보기 → 견적서·사업자 정보에서 등록할 수 있어요."
    var selectedId by rememberSaveableShareId()
    // 1차 분리(2026-06-18 사장님): "received" 공유받은 현장 | "shared" 내가 공유한 현장.
    //   협업 수락/진행 알림(주인 A)으로 들어오면 initialTab="shared" → 내가 공유한 현장부터. (2026-06-20 사장님)
    var topMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (initialTab == "shared") "shared" else "received") }
    // 기본은 업체별 — "업체별로 먼저 보이고 그다음 월별로. 현장순은 잘 안 볼 것 같다." (2026-10-16 사장님)
    var listView by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("biz") } // "biz" 업체별 | "date" 현장순
    var bizPartner by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) } // 업체별에서 고른 사장님 key
    // 「내가 공유한 현장」도 같은 틀 — [업체별]/[현장순] + 업체 드릴다운. 공유받은 쪽 상태와 **따로** 든다. (2026-10-17 사장님 "짝 맞추기")
    var myListView by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("biz") }
    var myPartner by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }   // 내가 부른 사장님 key
    var showTrash by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) } // 휴지통 보기
    val trashed by viewModel.trashed.collectAsState()
    // 협업 빼기 확인 대상 — 수락된(진행중) 건은 "그만두기"(상대 알림+양쪽 빠짐), 완료된 건 "정리"(내 목록만). null=닫힘. (2026-06-20 사장님)
    var confirmRemoveSite by remember { mutableStateOf<SharedSiteRepository.SharedSite?>(null) }
    // 내가(A) 공유한 현장 내리기/삭제 확인 대상. null=닫힘. (2026-06-23 사장님)
    var confirmCancelMine by remember { mutableStateOf<SharedSiteRepository.SharedSite?>(null) }
    // 완료 처리 확인 대상 — 완료를 누르면 등록한 계좌가 상대 사장님께 전달되므로 한 번 더 묻는다. null=닫힘. (2026-06-30 사장님)
    var confirmComplete by remember { mutableStateOf<SharedSiteRepository.SharedSite?>(null) }
    // 증거 사진 삭제 확인 — (shareId, 사진). null=닫힘. 내가 올린 사진만 ✕ 가 떠서 여기로 옴. (2026-07-07 사장님)
    var confirmDeletePhoto by remember { mutableStateOf<Pair<String, SharedSiteRepository.SharedPhoto>?>(null) }
    // 일당 지급(입금) 계좌 — 화면에서 인라인 등록/수정. prefs 는 비반응형이라 화면 상태로 들고 즉시 반영.
    var navChooserAddr by remember { mutableStateOf<String?>(null) } // 길찾기 앱 선택 다이얼로그(주소)
    var payoutBank by remember { mutableStateOf(viewModel.accountBank) }
    var payoutNo by remember { mutableStateOf(viewModel.accountNo) }
    var payoutHolder by remember { mutableStateOf(viewModel.accountHolder) }

    LaunchedEffect(Unit) { viewModel.load() }
    // 링크/알림으로 진입 — 목록 로드 후 그 현장 상세 1회 자동 열기(사용자가 뒤로 가면 다시 안 엶).
    //   ⚠️ 받은현장(sites)뿐 아니라 '내가 공유한'(mySharedSites)도 매칭 → 오너(A)가 댓글 알림 탭 시 오너 상세로. (2026-07-02)
    var consumedInitial by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // 딥링크(일정 등)로 특정 협업 상세를 바로 열고 들어온 경우 → 그 상세에서 뒤로가기 = 목록이 아니라 화면 자체를
    //   닫아 호출한 곳(일정)으로 돌아가야 함. 목록에서 탭해 연 상세는 뒤로=목록(기존). (2026-07-08 사장님 버그)
    var openedViaDeepLink by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // 거절 사유 고르기 대상 — 거절 누르면 사유 선택 시트. 만료된 요청 '지우기'는 사유 없이 바로. null=닫힘. (2026-07-08 사장님)
    var declineReasonTarget by remember { mutableStateOf<SharedSiteRepository.SharedSite?>(null) }
    LaunchedEffect(toast) {
        toast?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    val serverPartners by viewModel.partners.collectAsState()
    val mySharedSites by viewModel.mySharedSites.collectAsState()
    val selected = sites.firstOrNull { it.shareId == selectedId }
    // 내가(A) 공유한 현장을 열었을 때 — with-me 엔 없으니 by-me 에서 찾는다. 오너용 상세(댓글 중심). (2026-07-01 사장님)
    val selectedMine = if (selected == null) mySharedSites.firstOrNull { it.shareId == selectedId } else null
    // 알림/링크 진입 자동 상세 오픈 — 받은현장·내가공유한현장 둘 다 매칭. (2026-07-02 사장님)
    LaunchedEffect(sites, mySharedSites, initialShareId) {
        if (!consumedInitial && !initialShareId.isNullOrBlank() &&
            (sites.any { it.shareId == initialShareId } || mySharedSites.any { it.shareId == initialShareId })) {
            selectedId = initialShareId
            consumedInitial = true
            openedViaDeepLink = true   // 이 상세는 딥링크로 연 것 → 뒤로가기 시 화면 닫아 호출처(일정)로.
        }
    }
    // 휴지통에 넣은 건 목록·집계에서 제외. 거절(declined)/해제(ended)된 협업도 활성 목록에서 제외(기록은 서버 보존).
    val gone = setOf("declined", "ended")
    val activeSites = remember(sites, trashed) { sites.filter { it.shareId !in trashed && it.status !in gone } }
    val trashedSites = remember(sites, trashed) { sites.filter { it.shareId in trashed && it.status !in gone } }
    // 응답 안 한 요청(inbox) vs 수락한 현장 분리 — 맨 위 inbox 로 끌어올려 묻히지 않게. (2026-06-18 사장님)
    //   48h 지난 요청은 카드 자체 제거(2026-07-09 사장님). 12~48h 는 "지났어요" 상태로 계속 보임.
    val pendingSites = remember(activeSites) { activeSites.filter { it.status == "pending" && !viewModel.requestFullyExpired(it) }.sortedByDescending { it.createdAtMs } }
    val acceptedSites = remember(activeSites) { activeSites.filter { it.status != "pending" } }
    // 내가 공유한 현장(by-me) — 거절/종료 제외, 시공일 가까운 순. (2026-06-18 사장님)
    val myActiveShared = remember(mySharedSites) {
        mySharedSites.filter { it.status !in gone }.sortedByDescending { it.scheduledAtMs }
    }
    // 업체별: 받은 현장을 **번호+이름**으로 묶고(공유에 적힌 상호가 이름), 서버 §B 는 합계 보강에만.
    //   전엔 서버 §B 가 있으면 그걸 그대로 썼는데, §B 는 번호로만 묶고 이름은 가입자 명부라
    //   해시줄눈·하우스픽·태그줄눈이 「사장님」 한 줄로 뭉쳤다. 셈은 CollabPartnerGroups 한 곳. (2026-10-16 사장님)
    val partnerGroups = remember(acceptedSites, serverPartners) {
        CollabPartnerGroups.merge(CollabPartnerGroups.group(acceptedSites), serverPartners)
    }
    val openPartner = partnerGroups.firstOrNull { it.key == bizPartner }
    // 내가 공유한 현장 → 내가 부른 사장님별(상대 번호로 묶음 — 상호 갈려도 번호 같으면 한 업체). 셈은 CollabPartnerGroups.groupByPartner 한 곳.
    val myPartnerGroups = remember(myActiveShared) { CollabPartnerGroups.groupByPartner(myActiveShared) }
    val openMyPartner = if (topMode == "shared") myPartnerGroups.firstOrNull { it.key == myPartner } else null
    BackHandler(enabled = selected != null || selectedMine != null || bizPartner != null || myPartner != null || showTrash) {
        when {
            // 딥링크로 연 상세면 목록 말고 화면 자체를 닫아 호출처(일정)로. (2026-07-08 사장님)
            (selected != null || selectedMine != null) && openedViaDeepLink -> { openedViaDeepLink = false; onBack() }
            selected != null || selectedMine != null -> selectedId = null
            showTrash -> showTrash = false
            topMode == "shared" -> myPartner = null
            else -> bizPartner = null
        }
    }
    // 상세 열면 그 현장 증거사진·댓글 로드(받은현장·내가공유한현장 둘 다).
    LaunchedEffect(selectedId) {
        if (selectedId == null) openedViaDeepLink = false   // 상세 닫히면 딥링크 플래그도 해제(목록서 다시 탭한 건 정상 동작)
        val s = sites.firstOrNull { it.shareId == selectedId } ?: mySharedSites.firstOrNull { it.shareId == selectedId }
        if (s != null) { viewModel.loadPhotos(s.shareId); viewModel.loadComments(s.shareId) }
    }
    // 📸 매니저(앱 수명)가 사진 한 장을 올릴 때마다 — 그 현장이 열려 있으면 새로고침해 썸네일이 실제 사진으로 바뀐다.
    LaunchedEffect(selectedId) {
        val id = selectedId ?: return@LaunchedEffect
        viewModel.photoUploaded.collect { if (it == id) viewModel.loadPhotos(id) }
    }
    // 🚫 같은 사진 건너뜀 안내 — 매니저가 보낸 한 줄을 토스트로. (2026-11-04 사장님)
    LaunchedEffect(Unit) {
        viewModel.photoMessage.collect {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    // 댓글 자동 새로고침(폴링) — 카톡처럼 상대 댓글이 저절로 올라오게. 상세 열린 동안 4초 간격. (2026-07-01 사장님)
    LaunchedEffect(selectedId) {
        val id = selectedId
        if (id.isNullOrBlank()) return@LaunchedEffect
        if (sites.none { it.shareId == id } && mySharedSites.none { it.shareId == id }) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(4000)
            viewModel.loadComments(id)
        }
    }
    // §E: 출발 누른 현장의 3km 자동 도착 펜스 등록(위치 권한 받은 뒤).
    val locationPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val s = sites.firstOrNull { it.shareId == selectedId }
        if (granted && s != null) {
            scope.launch { com.detailline.callfollowcrm.service.GeofenceManager.registerCollabArrival(context, s.shareId, s.addr) }
            android.widget.Toast.makeText(context, "현장 3km 자동 도착이 켜졌어요", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun armCollabArrival(site: SharedSiteRepository.SharedSite) {
        if (site.addr.isNullOrBlank()) return
        if (com.detailline.callfollowcrm.service.GeofenceManager.hasFineLocation(context)) {
            scope.launch { com.detailline.callfollowcrm.service.GeofenceManager.registerCollabArrival(context, site.shareId, site.addr) }
        } else {
            locationPerm.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    Scaffold(
        containerColor = TossGrayBg,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            selected != null -> siteDisplayName(selected)
                            selectedMine != null -> siteDisplayName(selectedMine)
                            showTrash -> "휴지통"
                            openPartner != null -> openPartner.name
                            openMyPartner != null -> openMyPartner.name
                            else -> "협업 현장"
                        },
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TossTextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        when {
                            (selected != null || selectedMine != null) && openedViaDeepLink -> { openedViaDeepLink = false; onBack() }
                            selected != null || selectedMine != null -> selectedId = null
                            showTrash -> showTrash = false
                            openMyPartner != null -> myPartner = null
                            bizPartner != null -> bizPartner = null
                            else -> onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", tint = TossTextPrimary)
                    }
                },
                actions = {
                    // 휴지통 들어가기 — 메인 목록에서 휴지통에 뭔가 있을 때만.
                    if (selected == null && selectedMine == null && !showTrash && bizPartner == null && openMyPartner == null && trashedSites.isNotEmpty()) {
                        IconButton(onClick = { showTrash = true }) {
                            Icon(Icons.Outlined.Delete, "휴지통", tint = TossTextSecondary)
                            Text("${trashedSites.size}", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = CollabPurple, modifier = Modifier.padding(start = 1.dp, bottom = 14.dp))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TossGrayBg)
            )
        }
    ) { inner ->
        // 목록/상세/휴지통/탭/업체드릴다운이 스크롤 상태 하나를 공유 → 뷰 바뀔 때 이전 위치가 남아 '중간부터' 보이던 버그.
        //   뷰 정체성(아래 상태들)이 바뀌면 맨 위로. (2026-08-03 사장님 — 더보기 서브탭과 같은 부류)
        val scrollState = rememberScrollState()
        LaunchedEffect(selectedId, topMode, bizPartner, myPartner, showTrash, listView, myListView) { scrollState.scrollTo(0) }
        // 🔔 새 댓글 알림이면 상세 열고 현장 한마디(댓글)로 스크롤 — 로직은 SharedSiteParts 한 곳.
        FocusCommentScroll(focusComment, selectedId, initialShareId, scrollState)
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .background(TossGrayBg)
                .keyboardPadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            if (showTrash && selected == null && selectedMine == null) {
                TrashView(
                    trashedSites = trashedSites,
                    onRestore = {
                        viewModel.restore(it.shareId)
                        android.widget.Toast.makeText(context, "되살렸어요", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    onOpen = { selectedId = it.shareId }
                )
            } else if (selected == null && selectedMine == null) {
                // 1차 분리: [공유받은 현장] [내가 공유한 현장]. 업체별 드릴다운(openPartner · openMyPartner) 중엔 숨김. (2026-06-18 사장님)
                if (openPartner == null && openMyPartner == null) {
                    CollabTopTabs(topMode, onSelect = { topMode = it; bizPartner = null; myPartner = null })
                    Spacer(Modifier.height(12.dp))
                }
                if (topMode == "shared") {
                    // 공유받은 쪽과 같은 틀(업체별/현장순 + 업체 드릴다운) — SharedSiteMyShared.kt. (2026-10-17 사장님)
                    MySharedArea(
                        sites = myActiveShared,
                        loading = loading,
                        loadedOnce = loadedOnce,
                        noBizPhone = viewModel.noBizPhone,
                        listView = myListView,
                        onListView = { myListView = it; myPartner = null },
                        partnerGroups = myPartnerGroups,
                        openPartner = openMyPartner,
                        onPickPartner = { myPartner = it },
                        onOpen = { selectedId = it.shareId },
                        onDelete = { confirmCancelMine = it }
                    )
                } else {
                    // 맨 위: 응답 안 한 협업 요청 inbox — 푸시 놓쳐도 여기서 바로 수락/거절. (2026-06-18 사장님)
                    if (openPartner == null && pendingSites.isNotEmpty()) {
                        PendingInbox(
                            sites = pendingSites,
                            myJobs = myJobs,
                            // 🤝 이 사장님과 **해온 이력** — 수락 판단의 절반이다. (2026-09-30 사장님)
                            partners = serverPartners,
                            doneSites = sites,
                            blockReason = { viewModel.cannotAcceptReason(it) },
                            onAccept = { site ->
                                // 🚧 **못 받을 요청이면 받지 않는다.** 왜인지도 같이 말한다. (2026-10-01)
                                val why = viewModel.cannotAcceptReason(site)
                                if (why != null) {
                                    android.widget.Toast.makeText(context, why, android.widget.Toast.LENGTH_LONG).show()
                                } else viewModel.respond(site, true)
                            },
                            // 거절 = 사유 고르기 시트(요청자에게 전달). 못 받을 요청 '지우기'는 사유 없이 바로. (2026-07-08 사장님)
                            //   지난 날짜 현장에 거절 사유를 고르게 하는 건 말이 안 된다.
                            onReject = { site ->
                                if (viewModel.cannotAcceptReason(site) != null) viewModel.respond(site, false)
                                else declineReasonTarget = site
                            },
                            onOpen = { selectedId = it.shareId }
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                    ListArea(
                        sites = acceptedSites,
                        loading = loading,
                        loadedOnce = loadedOnce,
                        noBizPhone = viewModel.noBizPhone,
                        hasPending = pendingSites.isNotEmpty(),
                        listView = listView,
                        onListView = { listView = it; bizPartner = null },
                        partnerGroups = partnerGroups,
                        openPartner = openPartner,
                        onPickPartner = { bizPartner = it },
                        onOpen = { selectedId = it.shareId },
                        onTrash = { confirmRemoveSite = it }   // 바로 안 빼고 확인부터 — 수락된 협업은 상대에게 알림이 감. (2026-06-20 사장님)
                    )
                }
            } else if (selected != null) {
                DetailBody(
                    site = selected,
                    myJobs = myJobs,
                    hasAccount = payoutNo.isNotBlank(),
                    payoutBank = payoutBank,
                    payoutNo = payoutNo,
                    payoutHolder = payoutHolder,
                    onSavePayout = { b, n, h ->
                        viewModel.saveAccount(b, n, h)
                        payoutBank = b.trim(); payoutNo = n.trim(); payoutHolder = h.trim()
                    },
                    blockReason = viewModel.cannotAcceptReason(selected),
                    photos = photos,
                    pending = pendingPhotos,
                    comments = comments,
                    commentBusy = commentBusy,
                    myPhone = viewModel.myPhoneDigits,
                    onSendComment = { body, onResult -> viewModel.postComment(selected.shareId, body, onResult) },
                    onPickPhoto = {
                        pendingUploadShareId = selected.shareId
                        showPhotoPicker = true
                    },
                    onViewPhoto = { fullscreenPhoto = it },
                    onDeletePhoto = { confirmDeletePhoto = selected.shareId to it },
                    onRetryPhoto = { pp -> viewModel.retryPhoto(pp) { uri -> com.detailline.callfollowcrm.util.ImageEncoder.uriToJpegBase64(context.applicationContext, uri) } },
                    onNavigate = { addr ->
                        // 처음이면 지도앱 선택받고 기억, 다음부터 바로 그 앱으로. (2026-06-14 사장님)
                        val saved = viewModel.navApp()
                        if (saved.isBlank()) navChooserAddr = addr
                        else com.detailline.callfollowcrm.util.NavApps.launch(context, saved, addr)
                    },
                    onProgress = { step ->
                        if (step == SharedSiteRepository.Progress.DEPARTED && isBeforeScheduledDay(selected.scheduledAtMs)) {
                            // 미래 시공의 출발을 미리 못 누르게 — 그날만 누를 수 있음. (2026-06-23 사장님)
                            android.widget.Toast.makeText(context, "아직 시공일이 아니에요. 출발은 시공 당일에 누를 수 있어요.", android.widget.Toast.LENGTH_LONG).show()
                        } else if (step == SharedSiteRepository.Progress.COMPLETED && payoutNo.isBlank()) {
                            android.widget.Toast.makeText(context, accountPrompt, android.widget.Toast.LENGTH_LONG).show()
                        } else if (step == SharedSiteRepository.Progress.COMPLETED) {
                            // 완료 = 등록한 계좌가 상대 사장님께 전달됨 → 바로 처리하지 말고 한 번 더 확인. (2026-06-30 사장님)
                            confirmComplete = selected
                        } else {
                            viewModel.updateProgress(selected, step)
                            // §E: 출발 알리면 그 현장 3km 자동 도착 켜기(권한 받고). 도착/완료면 펜스 정리.
                            when (step) {
                                SharedSiteRepository.Progress.DEPARTED -> armCollabArrival(selected)
                                SharedSiteRepository.Progress.ARRIVED,
                                SharedSiteRepository.Progress.COMPLETED ->
                                    com.detailline.callfollowcrm.service.GeofenceManager.removeCollabArrival(context, selected.shareId)
                                else -> {}
                            }
                        }
                    },
                    onRespond = { accept ->
                        // 🚧 **여긴 전에 아무것도 안 봤다.** (2026-10-01 사장님 "날짜가 지난 협업요청이 수락이 되네..?")
                        //   받은함 카드만 만료를 봤고, 열어서 수락하면 **지난 날짜도 그냥 들어갔다.**
                        val why = viewModel.cannotAcceptReason(selected)
                        when {
                            accept && why != null ->
                                android.widget.Toast.makeText(context, why, android.widget.Toast.LENGTH_LONG).show()
                            accept -> viewModel.respond(selected, true)
                            why != null -> { viewModel.respond(selected, false); if (openedViaDeepLink) { openedViaDeepLink = false; onBack() } else selectedId = null }  // 못 받을 요청 '지우기'
                            else -> declineReasonTarget = selected   // 거절 = 사유 고르기 시트
                        }
                    },
                    onLeave = { confirmRemoveSite = selected }
                )
            } else if (selectedMine != null) {
                // 내가(A) 공유한 현장 상세 — 댓글 중심(협업 사장과 논의). (2026-07-01 사장님)
                val mine = selectedMine
                OwnerSharedDetail(
                    site = mine,
                    photos = photos,
                    pending = pendingPhotos,
                    comments = comments,
                    commentBusy = commentBusy,
                    myPhone = viewModel.myPhoneDigits,
                    onPickPhoto = { pendingUploadShareId = mine.shareId; showPhotoPicker = true },
                    onViewPhoto = { fullscreenPhoto = it },
                    onDeletePhoto = { confirmDeletePhoto = mine.shareId to it },
                    onRetryPhoto = { pp -> viewModel.retryPhoto(pp) { uri -> com.detailline.callfollowcrm.util.ImageEncoder.uriToJpegBase64(context.applicationContext, uri) } },
                    onSendComment = { body, onResult -> viewModel.postComment(mine.shareId, body, onResult) },
                    onCancel = { confirmCancelMine = mine }
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    // 길찾기 앱 선택 — 한 번 고르면 기억(기본값). (2026-06-14 사장님)
    navChooserAddr?.let { addr ->
        androidx.compose.material3.AlertDialog(
            containerColor = Color.White,
            tonalElevation = 0.dp,
            onDismissRequest = { navChooserAddr = null },
            title = { Text("어떤 지도로 안내할까요?", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("한 번 고르면 다음부터 바로 그 앱으로 열려요.", fontSize = 13.sp, color = TossTextTertiary)
                    Spacer(Modifier.height(10.dp))
                    com.detailline.callfollowcrm.util.NavApps.ALL.forEach { app ->
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(TossGrayBg)
                                .clickable {
                                    viewModel.setNavApp(app)
                                    com.detailline.callfollowcrm.util.NavApps.launch(context, app, addr)
                                    navChooserAddr = null
                                }
                                .padding(vertical = 13.dp, horizontal = 14.dp)
                        ) {
                            Text(
                                com.detailline.callfollowcrm.util.NavApps.label(app),
                                fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TossTextPrimary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { navChooserAddr = null }) {
                    Text("취소", color = TossTextSecondary)
                }
            }
        )
    }

    // 거절 사유 고르기 — 고르면 요청자(A)에게 전달돼 "왜 거절했는지" 알게. (2026-07-08 사장님)
    declineReasonTarget?.let { site ->
        DeclineReasonSheet(
            ownerName = site.ownerName,
            onPick = { reason ->
                viewModel.respond(site, false, reason)
                declineReasonTarget = null
                // 알림(딥링크)으로 들어와 거절했으면 화면을 닫아 원래 자리로 — 빈 목록에 덩그러니 안 남게. (2026-11-23 사장님)
                if (openedViaDeepLink) { openedViaDeepLink = false; onBack() } else selectedId = null
            },
            onDismiss = { declineReasonTarget = null }
        )
    }

    // 협업 빼기 확인 — 수락된(진행중) 건은 그만두기(상대 알림+양쪽 빠짐), 완료된 건 정리(내 목록만). (2026-06-20 사장님)
    confirmRemoveSite?.let { s ->
        val done = s.progress == SharedSiteRepository.Progress.COMPLETED
        androidx.compose.material3.AlertDialog(
            containerColor = Color.White,
            tonalElevation = 0.dp,
            onDismissRequest = { confirmRemoveSite = null },
            title = { Text(if (done) "이 현장을 정리할까요?" else "협업을 그만할까요?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (done) "끝난 현장이에요. 내 목록에서만 치워요. (사진·진행 기록은 남아요)"
                    else "${s.ownerName}님께 '협업을 그만뒀어요' 알림이 가요. 사진·메모·진행 기록은 그대로 남아요."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmRemoveSite = null
                    if (done) {
                        viewModel.trash(s.shareId)
                        android.widget.Toast.makeText(context, "목록에서 정리했어요 — 우상단 에서 되살릴 수 있어요", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        viewModel.leaveCollab(s)
                    }
                    if (selectedId == s.shareId) selectedId = null
                }) { Text(if (done) "정리" else "그만하기", color = AppTheme.colors.unpaid, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmRemoveSite = null }) {
                    Text(if (done) "그대로 둘게요" else "계속 함께", color = TossTextSecondary)
                }
            }
        )
    }

    // 내가(A) 공유한 현장 내리기/삭제 — 수락 전이면 취소, 수락 후면 상대에 해제 알림. (2026-06-23 사장님)
    confirmCancelMine?.let { s ->
        val pending = s.status == "pending"
        androidx.compose.material3.AlertDialog(
            containerColor = Color.White,
            tonalElevation = 0.dp,
            onDismissRequest = { confirmCancelMine = null },
            title = { Text(if (pending) "공유를 취소할까요?" else "이 현장을 내릴까요?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (pending) "아직 상대가 수락 전이에요. 조용히 취소돼요. (사진·기록은 남아요)"
                    else "${s.partnerName ?: "함께하는"} 사장님께 '협업이 해제됐어요' 알림이 가요. 사진·메모·진행 기록은 그대로 남아요."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val site = s; confirmCancelMine = null; viewModel.cancelMyShared(site)
                }) { Text(if (pending) "취소하기" else "내리기", color = AppTheme.colors.unpaid, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmCancelMine = null }) {
                    Text("그대로 둘게요", color = TossTextSecondary)
                }
            }
        )
    }

    // 완료 처리 확인 — 완료로 바꾸면 등록한 계좌가 상대 사장님께 전달돼요. (2026-06-30 사장님)
    confirmComplete?.let { s ->
        androidx.compose.material3.AlertDialog(
            containerColor = Color.White,
            tonalElevation = 0.dp,
            onDismissRequest = { confirmComplete = null },
            title = { Text("완료로 바꿀까요?", fontWeight = FontWeight.Bold) },
            text = { Text("완료로 바꾸면 등록한 계좌가 상대 사장님께 전달돼요. 진행할까요?") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmComplete = null
                    viewModel.updateProgress(s, SharedSiteRepository.Progress.COMPLETED)
                    // §E: 완료면 현장 3km 자동 도착 펜스 정리.
                    com.detailline.callfollowcrm.service.GeofenceManager.removeCollabArrival(context, s.shareId)
                }) { Text("완료 처리", color = ProtoSuccess, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmComplete = null }) {
                    Text("취소", color = TossTextSecondary)
                }
            }
        )
    }

    // 증거 사진 삭제 확인 — 내가 올린 사진 ✕ 탭 → 여기. 되돌릴 수 없어 한 번 더 묻는다. (2026-07-07 사장님)
    confirmDeletePhoto?.let { (sid, photo) ->
        androidx.compose.material3.AlertDialog(
            containerColor = Color.White,
            tonalElevation = 0.dp,
            onDismissRequest = { confirmDeletePhoto = null },
            title = { Text("이 사진을 삭제할까요?", fontWeight = FontWeight.Bold) },
            text = { Text("내가 올린 증거 사진을 지워요. 되돌릴 수 없어요.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    viewModel.deletePhoto(sid, photo.photoId)
                    confirmDeletePhoto = null
                }) { Text("삭제", color = AppTheme.colors.unpaid, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmDeletePhoto = null }) {
                    Text("그대로 두기", color = TossTextSecondary)
                }
            }
        )
    }

    // 증거사진 풀스크린 뷰어 — 카톡식: 전체화면 검정 배경 + 사진 가운데, 아무데나 탭하면 닫힘. (2026-07-01 사장님)
    //   usePlatformDefaultWidth=false 라야 다이얼로그가 화면 가득(예전엔 좁은 카드라 세로사진이 하단에 붙어 보였음).
    // 📷 협업 현장 사진 — **돌려 보기만** 된다(남의 사진). 공용 뷰어. (2026-10-01)
    //   전엔 크게 보기만 되고 돌릴 수가 없었다 — 누운 사진은 누운 채로 봐야 했다.
    fullscreenPhoto?.let { bmp ->
        // 크게보기는 원본(dataUrl)에서 고해상 재디코딩 — 512 썸네일을 키워 흐리던 것 수정. (2026-11-11)
        //   클릭된 비트맵으로 그 SharedPhoto 를 찾아 dataUrl 을 얻는다(서브 컴포저블 시그니처 안 바꿈).
        val dataUrl = photos.firstOrNull { it.bitmap === bmp }?.dataUrl.orEmpty()
        val viewerPhoto = if (dataUrl.isNotBlank())
            com.detailline.callfollowcrm.presentation.component.ViewerPhoto.OfRemote(bmp, dataUrl)
        else com.detailline.callfollowcrm.presentation.component.ViewerPhoto.OfBitmap(bmp)
        com.detailline.callfollowcrm.presentation.component.FullscreenPhotoViewer(
            photos = listOf(viewerPhoto),
            onDismiss = { fullscreenPhoto = null }
        )
    }

    // 📅 협업 증거사진도 「그 날짜(시공일) 사진만」 먼저 모아 보여준다 — 기존 현장사진과 **같은 공용**(SitePhotoDatePicker). (2026-11-22 사장님)
    //   협업현장은 하루짜리(scheduledAtMs)라 workDays=1. 올리려는 현장(받은·내가공유 둘 다)을 shareId 로 찾아 그 날짜를 쓴다.
    //   권한 거부면 기존 시스템 선택기로 폴백(photoPicker). 둘 다 uploadPickedPhotos 한 길로 올라간다.
    val pendingPhotoSite = remember(pendingUploadShareId, sites, mySharedSites) {
        (sites + mySharedSites).firstOrNull { it.shareId == pendingUploadShareId }
    }
    val launchSitePhotoPicker = rememberSitePhotoPickerLaunch(
        customerName = null,                 // 협업엔 "고객" 개념이 없다 → 배너는 "현장 + 주소"
        address = pendingPhotoSite?.addr,
        scheduledWorkDate = pendingPhotoSite?.scheduledAtMs,
        scheduledWorkDays = 1,
        maxPick = 20,
        onFallbackSystemPicker = {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onPicked = { uris -> uploadPickedPhotos(uris) }
    )
    LaunchedEffect(showPhotoPicker) {
        if (showPhotoPicker) {
            showPhotoPicker = false
            launchSitePhotoPicker()
        }
    }
}

/** 협업 현장 목록 — 프로토 b-list: 현장순 / 업체별 세그먼트. 업체별은 로드된 현장을 사장님별로 묶음. */
@Composable
private fun ListArea(
    sites: List<SharedSiteRepository.SharedSite>,
    loading: Boolean,
    loadedOnce: Boolean,
    noBizPhone: Boolean,
    hasPending: Boolean = false,
    listView: String,
    onListView: (String) -> Unit,
    partnerGroups: List<CollabPartnerGroups.Group>,
    openPartner: CollabPartnerGroups.Group?,
    onPickPartner: (String) -> Unit,
    onOpen: (SharedSiteRepository.SharedSite) -> Unit,
    onTrash: (SharedSiteRepository.SharedSite) -> Unit
) {
    // 빈 화면에서 "내가 먼저 같이 하자고 하려면" — 어디서 하는지만 알려준다. (2026-09-22 사장님)
    var howToShare by remember { mutableStateOf(false) }
    if (howToShare) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { howToShare = false },
            containerColor = Color.White,
            tonalElevation = 0.dp,
            title = { Text("같이 할 사장님 부르기", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TossTextPrimary) },
            text = {
                Text(
                    "일정에서 현장을 고르고 [같이 할 사장님]을 누르면 돼요.\n\n" +
                        "고른 사장님한테 알림이 가고, 수락하면 '내가 공유한 현장'에 쌓여요.",
                    fontSize = 13.5.sp, color = TossTextSecondary, lineHeight = 21.sp
                )
            },
            confirmButton = {
                Text("알겠어요", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.primary,
                    modifier = Modifier.clickable { howToShare = false }.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        )
    }
    when {
        noBizPhone -> EmptyCard(
            "먼저 사업자 전화를 등록해주세요",
            "더보기 → 견적서·사업자 정보에서 전화번호를 넣으면,\n다른 사장님이 그 번호로 현장을 공유할 수 있어요.",
            tall = true
        )
        // 💀 처음 당기는 중 — 빈 카드 대신 스켈레톤("곧 떠요"). 사장 목록이 툭 튀어나오지 않게. (2026-11-03 사장님 "스켈레톤이 어울릴듯")
        sites.isEmpty() && loading -> com.detailline.callfollowcrm.presentation.theme.CardListSkeleton(count = 3)
        // 위 inbox 에 응답 안 한 요청이 있으면 큰 빈 카드 대신 가벼운 안내(모순 방지).
        sites.isEmpty() && hasPending -> Text(
            "수락하면 여기 '공유받은 현장'에 쌓여요.",
            fontSize = 12.5.sp, color = TossTextTertiary, fontWeight = FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
        )
        // 🔌 한 번도 서버에서 못 받아왔는데 비어 있으면 = "없음"이 아니라 "못 불러옴"(느림/오프라인). (2026-10-19 사장님: 둘 다 빈 창)
        sites.isEmpty() && !loadedOnce -> EmptyCard(
            "불러오는 중…",
            "연결이 느려요 — 아래로 당겨 새로고침 해보세요.",
            tall = true
        )
        sites.isEmpty() -> EmptyCard(
            "아직 공유받은 현장이 없어요",
            "다른 사장님이 현장을 공유하면 여기에 모여요.\n그 사장님의 다른 고객은 안 보여요.",
            tall = true,
            action = "내가 먼저 같이 하자고 하려면",
            onAction = { howToShare = true }
        )
        // 업체별 → 사장님 한 명 선택: 그 사장님과 한 현장 전부 + 받은 일당 합계
        openPartner != null -> {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CollabPurpleSoft)
                    .border(1.dp, Color(0xFFE2D8FB), RoundedCornerShape(16.dp)).padding(15.dp)
            ) {
                Text("${openPartner.name}과 함께한 현장", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.categoryText)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("함께한 현장 ${openPartner.count}곳", fontSize = 12.5.sp, color = Color(0xFF5A4A7A), fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("받은 일당 ", fontSize = 12.sp, color = Color(0xFF5A4A7A))
                    Text("${openPartner.wageSum}만원", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = CollabPurple)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("금액은 나와 이 사장님 사이 일당만 보여요. 완료된 현장 기준이에요.",
                fontSize = 11.sp, color = TossTextTertiary, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
            // 🧾 정산서 한 장 — 완료 건만 모아 이미지로(갤러리 저장·공유). 버튼·미리보기는 SharedSiteSettlement.kt. (2026-10-17 사장님)
            SettlementStatementButton(openPartner)
            Spacer(Modifier.height(10.dp))
            // 달별로 — 「2026년 10월 · 3곳 · 받은 일당 45만원」 머리 + 그 달 현장. 최신 달이 위. (2026-10-16 사장님 "월별로 보여야지")
            //   달 머리를 누르면 접힘/펼침 — 기본은 최근 달만 펼침(달이 쌓여도 머리만 쭉). 판단은 MonthFold 한 곳. (2026-10-17 사장님)
            val months = remember(openPartner.sites) { CollabPartnerGroups.byMonth(openPartner.sites) }
            val fold = rememberMonthFold(months)
            months.forEach { month ->
                // 달 머리줄은 SharedSiteRows.kt 의 CollabMonthHeader 한 곳 — 「내가 공유한 현장」과 같은 얼굴.
                val open = fold.isOpen(month.ym)
                CollabMonthHeader(month.ym, "${month.count}곳" + (if (month.wageSum > 0) " · 받은 일당 ${month.wageSum}만원" else ""),
                    open = open, onToggle = { fold.toggle(month.ym) })
                if (open) month.sites.forEach { site ->
                    // 업체 내역 줄 = 날짜 기둥 + 단지명/도로명 2줄 + 상태·일당 (프로토 확정 2026-10-17). 손잡기·업체명·출근시간 없음 — 이미 그 업체 화면.
                    SiteRow(site, onClick = { onOpen(site) }, mode = SiteRowMode.PartnerDetail)
                    Spacer(Modifier.height(9.dp))
                }
                Spacer(Modifier.height(4.dp))
            }
            // 서버 전체이력 합계 > 지금 열 수 있는 현장 → 과거 현장은 합계에만 포함.
            if (openPartner.count > openPartner.sites.size) {
                Text("이전 현장 ${openPartner.count - openPartner.sites.size}곳은 합계에 포함돼요 (목록은 최근 것만 열려요).",
                    fontSize = 11.sp, color = TossTextTertiary, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp))
            }
        }
        else -> {
            SegTabs(listView, onListView)
            Spacer(Modifier.height(12.dp))
            if (listView == "date") {
                Text(
                    "다른 사장님과 같이 하는 현장이에요. 내 고객 목록과는 따로 모여요. (밀어서 휴지통)",
                    fontSize = 12.5.sp, color = TossTextTertiary, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
                )
                sites.forEach { site ->
                    SharedSwipeBox(onDelete = { onTrash(site) }) {
                        SiteRow(site, onClick = { onOpen(site) })
                    }
                    Spacer(Modifier.height(9.dp))
                }
                Text("초대받은 현장만 보여요. 상대 사장님의 다른 고객은 안 보여요.",
                    fontSize = 11.sp, color = TossTextTertiary, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            } else {
                Text(
                    "나를 부른 사장님별로 모았어요. 함께한 현장 수와 받은 일당 합계가 쌓여요.",
                    fontSize = 12.5.sp, color = TossTextTertiary, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
                )
                partnerGroups.forEach { g ->
                    PartnerRow(g, onClick = { onPickPartner(g.key) })
                    Spacer(Modifier.height(9.dp))
                }
                Text("업체를 누르면 그 사장님과 한 현장이 달별로 나와요.",
                    fontSize = 11.sp, color = TossTextTertiary, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            }
        }
    }
}


/**
 * 응답 안 한 협업 요청 inbox — 공유받은 현장 맨 위. 푸시를 놓쳐도 여기서 바로 수락/거절. (2026-06-18 사장님)
 *   17·24일 사건(요청을 다시 볼 곳이 없어 묻힘) 해결. 카드 본문 탭 = 상세, [수락]/[거절] = 바로 응답.
 *   수락 불가(지난 날짜·24h 만료 등)면 수락 막고 사유 + 거절은 '지우기'로. 버튼·판정은 상세와 공용(CollabRespondButtons·cannotAcceptReason, §12).
 */
@Composable
private fun PendingInbox(
    sites: List<SharedSiteRepository.SharedSite>,
    /** 🤝 내 시공 일정 — 「그날 되나?」를 말하려면 필요하다. (2026-09-30 사장님) */
    myJobs: List<com.detailline.callfollowcrm.domain.collab.CollabDayCheck.MyJob>,
    /** 🤝 사장님별 합계(몇 번 · 얼마 · 얼마 받음). 서버가 이미 세어 준다. */
    partners: List<SharedSiteRepository.Partner>,
    /** 🤝 이미 수락해 해온 현장들 — 달별로 묶는 데 쓴다. */
    doneSites: List<SharedSiteRepository.SharedSite>,
    /** 지금 수락할 수 없으면 **왜인지 한 줄**, 받을 수 있으면 null. [SharedSiteViewModel.cannotAcceptReason] */
    blockReason: (SharedSiteRepository.SharedSite) -> String?,
    onAccept: (SharedSiteRepository.SharedSite) -> Unit,
    onReject: (SharedSiteRepository.SharedSite) -> Unit,
    onOpen: (SharedSiteRepository.SharedSite) -> Unit
) {
    // 헤더: 🤝 새 협업 요청 [N] · 응답 기다려요
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp, bottom = 9.dp)) {
        Text("새 협업 요청 ", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.categoryText)
        Box(Modifier.clip(RoundedCornerShape(999.dp)).background(CollabPurple).padding(horizontal = 7.dp, vertical = 1.dp)) {
            Text("${sites.size}", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        }
        Spacer(Modifier.width(7.dp))
        Text("응답 기다려요", fontSize = 11.5.sp, color = TossTextTertiary, fontWeight = FontWeight.Medium)
    }
    sites.forEach { site ->
        val blockWhy = blockReason(site)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CollabPurpleSoft)
                .border(1.dp, Color(0xFFE2D8FB), RoundedCornerShape(14.dp))
                .clickable { onOpen(site) }
                .padding(14.dp)
        ) {
            // 🤝 **정할 거리는 셋뿐이다 — 어디·언제·얼마.** 한 장에 모은다. (2026-09-27 프로토 8ZuMJMLe)
            //   전엔 주소가 제목과 여기, 시각이 「오전 9시」와 「출근 오전 9시」로 **두 번씩** 나왔다.
            // ☎️ **번호를 문장 안에.** (2026-09-27 사장님)
            //   "디테일라인 사장(010-8005-6674)님이 같이 하재요 — 이 느낌?
            //    그래서 전화번호 부분만 클릭될 것 같은 색깔이나 두께를 주면 어떨까~?"
            //   버튼 밑에 번호를 따로 달면 그것도 중복이다 — 누가 불렀는지 말하는 자리가 제자리다.
            run {
                val dialCtx = LocalContext.current
                val ownerTel = com.detailline.callfollowcrm.util.PhoneNumberFormatter.format(site.ownerPhone)
                val annotated = androidx.compose.ui.text.buildAnnotatedString {
                    append(site.ownerName)
                    if (ownerTel.isNotBlank()) {
                        append(" 사장(")
                        pushStringAnnotation("tel", site.ownerPhone.filter { it.isDigit() })
                        withStyle(
                            androidx.compose.ui.text.SpanStyle(
                                color = AppTheme.colors.primary, fontWeight = FontWeight.Black,
                                textDecoration = TextDecoration.Underline
                            )
                        ) { append(ownerTel) }
                        pop()
                        append(")님이 같이 하재요")
                    } else {
                        append(" 사장님이 같이 하재요")
                    }
                }
                androidx.compose.foundation.text.ClickableText(
                    text = annotated,
                    style = AppType.body.copy(
                        fontWeight = FontWeight.ExtraBold, color = CollabPurple
                    ),
                    onClick = { off ->
                        annotated.getStringAnnotations("tel", off, off).firstOrNull()?.let { a ->
                            runCatching {
                                com.detailline.callfollowcrm.util.PhoneDialer.open(dialCtx, a.item)
                            }
                        }
                    }
                )
            }
            Spacer(Modifier.height(7.dp))
            // 📍 주소는 **여기 한 번만.** 잘리지 않게 두 줄까지.
            Text(
                com.detailline.callfollowcrm.util.AddressExtractor.tidyAddress(site.addr)
                    .takeIf { it.isNotBlank() } ?: siteDisplayName(site),
                fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TossTextPrimary, lineHeight = 21.sp,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            // 🤝 **결론을 맨 위에.** 수락할지는 「그날 내가 비었나」로 정해진다. (2026-09-30 사장님)
            //   "내 스케줄이 있는지 없는지 보고 수락을 해야 한단 말이지?
            //    근데 이 부분에 캘린더가 없으면 확인을 나갔다 와야 해."
            //   전엔 이 답이 화면에 없어 일정 탭으로 나갔다 와야 했다.
            val dayCheck = remember(site.shareId, site.scheduledAtMs, myJobs) {
                com.detailline.callfollowcrm.domain.collab.CollabDayCheck.check(
                    requestAtMs = site.scheduledAtMs,
                    // 자정(0시)으로 저장된 건 「시간 미정」이다 — 시간 비교를 하면 안 된다.
                    requestHasTime = timeText(site) != null,
                    myJobs = myJobs
                )
            }
            if (site.scheduledAtMs > 0L) {
                Spacer(Modifier.height(10.dp))
                CollabVerdict(dayCheck, timeText(site))
            }
            // 🤝 **이 사장님과 해온 이력.** (2026-09-30 사장님 "이력들도 보이면 좋을 것 같은데?")
            //   「그날 되나」 다음으로 수락을 가르는 건 **이 사람과 해봤나 · 돈은 제때 줬나**다.
            Spacer(Modifier.height(8.dp))
            CollabHistory(site, partners, doneSites)
            // 💬 **전해둘 말** — 주차·현관 비번이 여기 온다. 전엔 한 줄로 잘려서
            //   「현관 비번…」 하고 끊겼다. **비번이 잘리면 안 알려준 것과 같다.** (2026-09-30 사장님)
            site.workSummary?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(9.dp))
                Column(
                    Modifier.fillMaxWidth().clip(AppShape.md).background(Color.White)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text("전해둘 말", style = AppType.caption, fontWeight = FontWeight.ExtraBold,
                        color = TossTextTertiary)
                    Spacer(Modifier.height(3.dp))
                    Text(it, style = AppType.label, fontWeight = FontWeight.Bold, color = TossTextPrimary,
                        maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            // 언제·얼마 — 한 칸에 나란히. 일당은 수락 판단에 제일 중요하니 크게.
            Spacer(Modifier.height(11.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("언제", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF5A4A7A))
                    Spacer(Modifier.weight(1f))
                    Text(
                        buildString {
                            append(dayLabel(site.scheduledAtMs))
                            timeText(site)?.let { append(" "); append(it) }
                        },
                        fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TossTextPrimary
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(AppTheme.colors.line))
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("그날 일당", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF5A4A7A))
                    Spacer(Modifier.weight(1f))
                    Text(
                        site.dailyWage?.let { "${it}만원" } ?: "미정",
                        fontSize = 19.sp, fontWeight = FontWeight.ExtraBold,
                        color = if (site.dailyWage != null) AppTheme.colors.categoryText else TossTextTertiary
                    )
                }
            }
            // 📅 **그 주** — 앞뒤 며칠 어디 가는지. 점이 아니라 **동네 이름**으로
            //   (일정 탭 달력이 이미 그렇게 한다). (2026-09-30 사장님 "주소가 나와야지")
            if (site.scheduledAtMs > 0L) {
                Spacer(Modifier.height(9.dp))
                CollabWeekStrip(site.scheduledAtMs, myJobs)
            }
            if (blockWhy != null) {
                Spacer(Modifier.height(8.dp))
                // 왜 못 받는지는 [SharedSiteViewModel.cannotAcceptReason] 한 곳에서 온다 —
                //   화면이 제 나름대로 또 적으면 둘이 달라진다.
                Text("⏰ " + blockWhy, style = AppType.label,
                    color = com.detailline.callfollowcrm.presentation.theme.TossError, lineHeight = 16.sp)
            }
            Spacer(Modifier.height(11.dp))
            // 거절·수락 — 현장 상세와 **같은 공용 버튼**(§12). blockWhy 있으면 수락 막고 사유 토스트·거절='지우기'.
            CollabRespondButtons(
                blockReason = blockWhy,
                onReject = { onReject(site) },
                onAccept = { onAccept(site) }
            )
        }
        Spacer(Modifier.height(10.dp))
    }
    Text("푸시를 놓쳐도 여기서 바로 수락·거절할 수 있어요. 수락하면 아래 '공유받은 현장'으로 들어와요.",
        fontSize = 11.sp, color = TossTextTertiary, modifier = Modifier.padding(start = 2.dp, top = 1.dp))
}

// 「내가 공유한 현장」(MySharedArea — 업체별/현장순·업체 드릴다운)과 업체별 행(PartnerRow)은 같은 패키지 SharedSiteMyShared.kt —
//   공유받은·내가 공유한 둘이 같은 PartnerRow 를 쓴다. 업체별 묶기는 domain/collab/CollabPartnerGroups 한 곳. (2026-10-17)


/** 휴지통 — 밀어서 정리한 협업 현장. '되살리기'로 복구(기록 보존). */
@Composable
private fun TrashView(
    trashedSites: List<SharedSiteRepository.SharedSite>,
    onRestore: (SharedSiteRepository.SharedSite) -> Unit,
    onOpen: (SharedSiteRepository.SharedSite) -> Unit
) {
    Text("밀어서 정리한 협업 현장이에요. '되살리기'로 다시 목록에 올려요. (기록은 안 지워져요)",
        fontSize = 12.5.sp, color = TossTextTertiary, modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 10.dp))
    if (trashedSites.isEmpty()) {
        EmptyCard("휴지통이 비었어요", "밀어서 정리한 현장이 여기 모여요.")
    } else {
        trashedSites.forEach { site ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White)
                    .border(1.dp, AppTheme.colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).clickable { onOpen(site) }) {
                    Text(siteDisplayName(site), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TossTextSecondary)
                    Spacer(Modifier.height(2.dp))
                    Text(site.ownerName, fontSize = 12.sp, color = TossTextTertiary)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp)).background(CollabPurpleSoft)
                        .clickable { onRestore(site) }.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("되살리기", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = CollabPurple)
                }
            }
            Spacer(Modifier.height(9.dp))
        }
    }
}

// 현장 줄(SiteRow · 현장순 Feed · 업체 내역 PartnerDetail · 내가 공유한 MyShared)과 달 머리줄은 같은 패키지 SharedSiteRows.kt —
//   틀은 CollabPillarRow 한 곳. 이 파일은 더 키우지 않는다(size_guard).

/**
 * 🤝 협업 수락 카드의 **공용 거절·수락 버튼** — 받은요청 목록(PendingInbox)·현장 상세(DetailBody)
 *   **두 곳이 같은 모양·같은 판정**을 쓰게 한 곳(§12). 전엔 두 곳이 버튼을 따로 그려 11/12dp·
 *   흰+보라테두리/회색으로 어긋났고, 상세는 TTL 만 봐서 '지난 날짜'를 안 막았다.
 *   이제 둘 다 [blockReason](= SharedSiteViewModel.cannotAcceptReason) 하나로 판정한다 —
 *   있으면 수락 회색·탭하면 사유 토스트·거절='지우기', 없으면 거절/수락은 호출부 [onReject]·[onAccept].
 */
@Composable
private fun CollabRespondButtons(
    blockReason: String?,
    onReject: () -> Unit,
    onAccept: () -> Unit
) {
    val ctx = LocalContext.current
    val blocked = blockReason != null
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(TossGrayBg)
                .clickable { onReject() }.padding(vertical = 13.dp),
            contentAlignment = Alignment.Center
        ) { Text(if (blocked) "지우기" else "거절", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TossTextSecondary) }
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(if (blocked) Color(0xFFE2E6EC) else CollabPurple)
                .clickable {
                    if (blocked) android.widget.Toast.makeText(ctx, blockReason, android.widget.Toast.LENGTH_LONG).show()
                    else onAccept()
                }
                .padding(vertical = 13.dp),
            contentAlignment = Alignment.Center
        ) { Text("수락", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = if (blocked) TossTextTertiary else Color.White) }
    }
}

@Composable
private fun DetailBody(
    site: SharedSiteRepository.SharedSite,
    // 🤝 내 시공 일정 — 수락 전 "그날 되나 + 그 주 띠"에 필요(받은요청 목록과 같은 판정). (2026-11-24 사장님 안①)
    myJobs: List<com.detailline.callfollowcrm.domain.collab.CollabDayCheck.MyJob>,
    hasAccount: Boolean,
    payoutBank: String,
    payoutNo: String,
    payoutHolder: String,
    onSavePayout: (bank: String, no: String, holder: String) -> Unit,
    // 🚧 수락 불가 사유(= cannotAcceptReason). null 이면 받아도 됨. 받은요청 목록과 **같은 판정**(§12).
    blockReason: String?,
    photos: List<SharedSiteRepository.SharedPhoto>,
    pending: List<CollabPhotoUploadManager.Pending>,
    comments: List<SharedSiteRepository.SiteComment>,
    commentBusy: Boolean,
    myPhone: String,
    onSendComment: (String, onResult: (Boolean) -> Unit) -> Unit,
    onPickPhoto: () -> Unit,
    onViewPhoto: (android.graphics.Bitmap) -> Unit,
    onDeletePhoto: (SharedSiteRepository.SharedPhoto) -> Unit,
    onRetryPhoto: (CollabPhotoUploadManager.Pending) -> Unit = {},
    onNavigate: (String) -> Unit,
    onProgress: (SharedSiteRepository.Progress) -> Unit,
    onRespond: (Boolean) -> Unit,
    onLeave: () -> Unit
) {
    val ctx = LocalContext.current
    // 협업 현장 pill + 주인
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        PillStrong("협업 현장")
        Spacer(Modifier.width(8.dp))
        // ☎️ 상호만 적혀 있으면 어느 사장님인지 못 알아본다. 번호를 같이 적는다. (2026-09-27 사장님)
        Text(
            "${site.ownerName} 사장님과 함께" +
                (com.detailline.callfollowcrm.util.PhoneNumberFormatter.format(site.ownerPhone).takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
            fontSize = 12.5.sp, color = TossTextTertiary, fontWeight = FontWeight.Medium
        )
    }
    Spacer(Modifier.height(10.dp))

    // 📍 **언제·무엇·얼마** 한 칸. 주소는 아래 「현장 주소」 카드가 맡는다 — 두 번 안 쓴다.
    //   (2026-09-27 프로토 8ZuMJMLe · 사장님 "프로토 좋다~!")
    Card {
        InfoRow("언제", buildString {
            append(dayLabel(site.scheduledAtMs)); timeText(site)?.let { append(" "); append(it) }
        })
        site.workSummary?.let { Spacer(Modifier.height(9.dp)); InfoRow("시공", it) }
        // 수락 전(pending)엔 위 보라 카드가 일당을 크게 보여주므로 여기선 생략(중복 방지).
        if (site.status != "pending") site.dailyWage?.let { Spacer(Modifier.height(9.dp)); InfoRow("내 일당", "${it}만원") }
    }

    // 대표님 전달사항
    if (!site.memo.isNullOrBlank()) {
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(AppTheme.colors.cautionBg).border(1.dp, Color(0xFFF6E4B8), RoundedCornerShape(14.dp)).padding(13.dp)
        ) {
            Text("사장님 전달사항", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB8780A))
            Spacer(Modifier.height(5.dp))
            // 전달사항 안 전화번호는 탭하면 다이얼러에 바로 채워져 통화 편하게. (2026-07-01 사장님)
            LinkifiedMemo(site.memo, baseColor = Color(0xFF5A4A1F))
        }
    }

    // 초대 수락 전(pending) — 수락/거절. 수락해야 진행 단계가 열림.
    if (site.status == "pending") {
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CollabPurpleSoft)
                .border(1.dp, Color(0xFFE2D8FB), RoundedCornerShape(14.dp)).padding(14.dp)
        ) {
            Text("${site.ownerName} 사장님이 함께 하재요", fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.categoryText)
            Spacer(Modifier.height(4.dp))
            // "이 현장" 대신 실제 현장명(주소) + 날짜를 보여줌(사장님 요청 2026-06-18·06-20).
            Text("${siteDisplayName(site)} · ${dayLabel(site.scheduledAtMs)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF5A4A7A))
            Spacer(Modifier.height(8.dp))
            // 🤝 **그날 되나 + 그 주 일정** — 수락은 "그날 내가 비었나"로 정해진다(사장님). 받은요청 목록과
            //   **같은 판정·같은 조각**(CollabVerdict·CollabWeekStrip, §12). 전엔 상세엔 이게 없어 일정 탭으로 나갔다 와야 했다. (2026-11-24 사장님 안①)
            if (site.scheduledAtMs > 0L) {
                val dayCheck = com.detailline.callfollowcrm.domain.collab.CollabDayCheck.check(
                    requestAtMs = site.scheduledAtMs,
                    requestHasTime = timeText(site) != null,
                    myJobs = myJobs
                )
                CollabVerdict(dayCheck, timeText(site))
                Spacer(Modifier.height(8.dp))
                CollabWeekStrip(site.scheduledAtMs, myJobs)
                Spacer(Modifier.height(10.dp))
            }
            // 일당 = 수락 판단에 제일 중요 → 크게 강조(프로토 b-invite). 없으면 "미정".
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("그날 일당", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF5A4A7A))
                Spacer(Modifier.weight(1f))
                Text(
                    site.dailyWage?.let { "${it}만원" } ?: "미정",
                    fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                    color = if (site.dailyWage != null) AppTheme.colors.categoryText else TossTextTertiary
                )
            }
            site.timeLabel?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(7.dp))
                Text("출근 $it", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF5A4A7A))
            }
            Spacer(Modifier.height(10.dp))
            if (blockReason != null) {
                // 수락 불가(지난 날짜·수락시간 만료 등) — 왜인지 그대로 보여주고 수락은 막는다.
                //   판정·문구는 cannotAcceptReason 한 곳(받은요청 목록과 같은 기준·§12). 전엔 TTL 만 봐서 '지난 날짜'를 안 막았다.
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(AppTheme.colors.unpaidBg).border(1.dp, Color(0xFFF6C9C9), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Text("⏰ $blockReason", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = com.detailline.callfollowcrm.presentation.theme.TossError, lineHeight = 17.sp)
                }
            } else {
                Text("수락하면 내 '협업 현장'에 들어오고 진행을 같이 기록해요.", fontSize = 12.sp, color = Color(0xFF5A4A7A), lineHeight = 17.sp)
            }
            Spacer(Modifier.height(12.dp))
            // 거절·수락 — 받은요청 목록과 **같은 공용 버튼**(§12). 막힘이면 수락 회색·탭하면 사유 토스트.
            CollabRespondButtons(
                blockReason = blockReason,
                onReject = { onRespond(false) },
                onAccept = { onRespond(true) }
            )
        }
        return
    }

    // 진행 상황 (눌러서 알려요) — 수락된 현장만. (계좌는 맨 아래로 이동, 2026-06-21 사장님)
    Spacer(Modifier.height(16.dp))
    // 🗣️ **무엇을 누구에게** 알리는지 말한다. 「눌러서 알려요」만으론 알 수 없었다. (2026-09-27 프로토)
    SectionSub("어디까지 왔는지 — 누르면 부른 사장님께 알림이 가요")
    Stepper(site.progress)
    Spacer(Modifier.height(8.dp))

    val hasAddr = !site.addr.isNullOrBlank()
    when (site.progress) {
        SharedSiteRepository.Progress.ASSIGNED -> {
            // 🧭 길찾기 = 출발 (2026-11-04 사장님: "수동으로 출발 누르기 번거롭다"). 누르면 지도 열림 + 출발 자동 알림.
            //   ⚠️ 출발은 시공 당일부터 — 그 전엔 길만 열고 출발은 안 보낸다(onProgress 핸들러가 그날 아니면 안내 토스트).
            val beforeDay = isBeforeScheduledDay(site.scheduledAtMs)
            if (hasAddr) {
                StepActionButton("길찾기", ProtoBlue, Color.White) {
                    onNavigate(site.addr!!)                            // 지도 열기(처음이면 앱 고르기)
                    onProgress(SharedSiteRepository.Progress.DEPARTED) // 출발 자동(그날 아니면 핸들러가 안내)
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    if (beforeDay) "길찾기는 지금도 돼요. 출발 알림은 " + dayLabel(site.scheduledAtMs) + "부터 자동으로 가요."
                    else "길찾기를 누르면 출발이 자동으로 알려지고, 현장 3km·코앞에 오면 '거의 도착'·'도착'도 저절로 가요.",
                    fontSize = 11.5.sp, color = TossTextTertiary, lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 2.dp))
            } else {
                // 주소가 없으면 길찾기가 불가 → 기존 '출발 알리기' 버튼으로 폴백(시공 당일부터).
                StepActionButton(
                    if (beforeDay) "출발 알리기는 " + dayLabel(site.scheduledAtMs) + "부터" else "출발 알리기",
                    if (beforeDay) Color(0xFFE2E6EC) else ProtoBlue,
                    if (beforeDay) TossTextTertiary else Color.White
                ) {
                    onProgress(SharedSiteRepository.Progress.DEPARTED)
                }
            }
        }
        SharedSiteRepository.Progress.DEPARTED -> {
            StepActionButton("도착 알리기", ProtoBlue, Color.White) {
                onProgress(SharedSiteRepository.Progress.ARRIVED)
            }
            Spacer(Modifier.height(7.dp))
            Text("현장 3km·코앞에 들어가면 '거의 도착'·'도착'이 자동으로 가요. 자동이 안 잡히면 위 도착을 직접 눌러도 돼요.",
                fontSize = 11.5.sp, color = ProtoSuccess, lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 2.dp))
        }
        SharedSiteRepository.Progress.ARRIVED -> {
            StepActionButton(
                if (hasAccount) "완료 알리기" else "계좌 등록 후 완료 알리기",
                if (hasAccount) ProtoSuccess else Color(0xFFE2E6EC),
                if (hasAccount) Color.White else TossTextSecondary
            ) { onProgress(SharedSiteRepository.Progress.COMPLETED) }
            Spacer(Modifier.height(7.dp))
            Text(
                if (hasAccount) "완료를 누르면 주인 사장님께 '완료 + 내 입금 계좌'가 전달돼요."
                else "입금받을 계좌가 없어요. 맨 아래 '일당 지급계좌'를 먼저 등록하면 완료 시 자동 전달돼요.",
                fontSize = 11.5.sp, color = if (hasAccount) TossTextTertiary else com.detailline.callfollowcrm.presentation.theme.TossError,
                lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
        SharedSiteRepository.Progress.COMPLETED -> {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CollabPurpleSoft).padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) { Text("완료된 현장이에요 ✓", color = CollabPurple, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold) }
            Spacer(Modifier.height(8.dp))
            // 실수로 완료를 눌렀을 때 한 단계(도착)로 되돌리기 (2026-06-21 사장님)
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .border(1.dp, TossDivider, RoundedCornerShape(12.dp))
                    .clickable { onProgress(SharedSiteRepository.Progress.ARRIVED) }.padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) { Text("↩ 완료 되돌리기", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TossTextSecondary) }
        }
    }

    // 완료된 현장 = "이제 갈 곳"이 아니라 "끝나서 돈 받을 곳" → 길찾기 자리에 정산 한 줄(일당+계좌 전달)을 먼저. (2026-06-25 사장님)
    val completed = site.progress == SharedSiteRepository.Progress.COMPLETED
    if (completed) {
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(AppTheme.colors.doneBg).border(1.dp, Color(0xFFBFEBD4), RoundedCornerShape(16.dp)).padding(15.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("이 현장 일당", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3A8C63))
                Spacer(Modifier.weight(1f))
                Text(
                    site.dailyWage?.let { "${it}만원" } ?: "미정",
                    fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                    color = if (site.dailyWage != null) Color(0xFF0E9F56) else TossTextTertiary
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (hasAccount) "완료할 때 주인 사장님께 내 입금 계좌가 전달됐어요. 입금을 기다려요."
                else "계좌가 없어 전달 못 했어요. 맨 아래 '일당 지급계좌'를 등록하고 완료를 다시 눌러주세요.",
                fontSize = 11.5.sp, color = if (hasAccount) Color(0xFF3A8C63) else com.detailline.callfollowcrm.presentation.theme.TossError, lineHeight = 16.sp
            )
        }
    }

    // 현장 주소 — 큰 길찾기 버튼(2개라 조잡 + 출발 시 네비 자동열림)을 빼고, 오른쪽 위 작은 '복사' 아이콘만.
    //   주소를 복사해 원하는 지도앱에 붙여 쓰면 됨. (2026-06-26 사장님)
    if (hasAddr) {
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(AppTheme.colors.primaryBg).border(1.5.dp, Color(0xFFE2EDFD), RoundedCornerShape(16.dp)).padding(15.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("현장 주소", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = TossTextTertiary)
                Spacer(Modifier.weight(1f))
                // 복사 아이콘 버튼 — 주소를 클립보드로.
                Row(
                    Modifier.clip(RoundedCornerShape(9.dp)).background(Color.White)
                        .border(1.dp, Color(0xFFD6E4FB), RoundedCornerShape(9.dp))
                        .clickable {
                            val clip = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clip.setPrimaryClip(android.content.ClipData.newPlainText("현장 주소", site.addr))
                            android.widget.Toast.makeText(ctx, "주소를 복사했어요", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("복사", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = ProtoBlue)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(site.addr!!, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TossTextPrimary, lineHeight = 22.sp)
        }
    }

    // 📸 증거 사진 (proto b-detail) — 시공 전·작업 중 상태 = "원래 그랬어요" 증거.
    Spacer(Modifier.height(18.dp))
    SectionSub("현장 사진 · 증거용" + (if (photos.isNotEmpty()) " (${photos.size})" else ""))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(AppTheme.colors.cautionBg).border(1.dp, Color(0xFFF6E4B8), RoundedCornerShape(14.dp)).padding(13.dp)
    ) {
        Text("왜 찍어두나요?", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB8780A))
        Spacer(Modifier.height(5.dp))
        Text("시공 전·작업 중 현장 상태를 미리 찍어두면 \"이건 원래 그랬어요\" 증거가 돼요. 나중에 \"여기 망가뜨렸죠?\" 같은 누명·분쟁을 막아줍니다.",
            fontSize = 13.sp, color = Color(0xFF5A4A1F), lineHeight = 20.sp)
    }
    Spacer(Modifier.height(10.dp))
    PhotoGrid(photos = photos, pending = pending.filter { it.shareId == site.shareId }, onAdd = onPickPhoto, onView = onViewPhoto,
        myKind = "partner", onDelete = onDeletePhoto, onRetry = onRetryPhoto)   // B(협업자) 화면 → 내가 올린 = partner

    // 협업 사장끼리 현장 한 줄 논의 (2026-07-01 사장님) — 팀원 화면 코멘트처럼.
    Spacer(Modifier.height(18.dp))
    CollabCommentSection(comments = comments, myPhone = myPhone, busy = commentBusy, onSend = onSendComment)

    // 일당 지급계좌 — 맨 아래로 이동(이미 등록된 정보라 매번 위에 띄울 필요 없음). (2026-06-21 사장님)
    Spacer(Modifier.height(18.dp))
    CollabPayoutAccountSection(bank = payoutBank, no = payoutNo, holder = payoutHolder, onSave = onSavePayout)

    // 협업 그만하기 (B가 끝내기) — 사장님께 알림 + 기록 보존. 마음 안 맞을 때.
    Spacer(Modifier.height(14.dp))
    Text("협업 그만하기", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TossTextTertiary,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onLeave() }.padding(vertical = 11.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/**
 * 내가(A) 공유한 현장 상세 — 협업 사장과 "한 줄 논의"(댓글) 중심 + 기본 정보. (2026-07-01 사장님)
 *   B측 DetailBody 는 수락·진행 컨트롤이 있지만, A측은 이미 내 현장이라 정보 확인 + 댓글 + 내리기만.
 */
@Composable
private fun OwnerSharedDetail(
    site: SharedSiteRepository.SharedSite,
    photos: List<SharedSiteRepository.SharedPhoto>,
    pending: List<CollabPhotoUploadManager.Pending>,
    comments: List<SharedSiteRepository.SiteComment>,
    commentBusy: Boolean,
    myPhone: String,
    onPickPhoto: () -> Unit,
    onViewPhoto: (android.graphics.Bitmap) -> Unit,
    onDeletePhoto: (SharedSiteRepository.SharedPhoto) -> Unit,
    onRetryPhoto: (CollabPhotoUploadManager.Pending) -> Unit = {},
    onSendComment: (String, onResult: (Boolean) -> Unit) -> Unit,
    onCancel: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        PillStrong("내가 공유한 현장")
        Spacer(Modifier.width(8.dp))
        site.partnerName?.let { Text("${it} 사장님과", fontSize = 12.5.sp, color = TossTextTertiary, fontWeight = FontWeight.Medium) }
    }
    Spacer(Modifier.height(10.dp))
    Card {
        InfoRow("날짜", buildString { append(dayLabel(site.scheduledAtMs)); timeText(site)?.let { append(" · "); append(it) } })
        site.workSummary?.let { Spacer(Modifier.height(9.dp)); InfoRow("시공", it) }
        site.dailyWage?.let { Spacer(Modifier.height(9.dp)); InfoRow("그날 일당", "${it}만원") }
    }
    site.memo?.takeIf { it.isNotBlank() }?.let { memo ->
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(AppTheme.colors.cautionBg).border(1.dp, Color(0xFFF6E4B8), RoundedCornerShape(14.dp)).padding(13.dp)
        ) {
            Text("사장님 전달사항", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB8780A))
            Spacer(Modifier.height(5.dp))
            LinkifiedMemo(memo, baseColor = Color(0xFF5A4A1F))
        }
    }
    val statusText = when {
        site.status == "pending" -> "상대 사장님이 아직 수락 전이에요."
        site.progress == SharedSiteRepository.Progress.COMPLETED -> "완료된 현장이에요."
        site.status == "accepted" -> "함께 진행 중인 현장이에요."
        else -> ""
    }
    if (statusText.isNotBlank()) {
        Spacer(Modifier.height(10.dp))
        Text(statusText, fontSize = 12.5.sp, color = TossTextTertiary)
    }

    // 📸 현장 사진 — 협업 사장(B)이 올린 증거사진을 A 도 여기서 보고, 필요하면 직접 추가. (2026-07-02 사장님: 사진 푸시 탭 → 여기)
    Spacer(Modifier.height(18.dp))
    SectionSub("현장 사진 · 증거용" + (if (photos.isNotEmpty()) " (${photos.size})" else ""))
    PhotoGrid(photos = photos, pending = pending.filter { it.shareId == site.shareId }, onAdd = onPickPhoto, onView = onViewPhoto,
        myKind = "owner", onDelete = onDeletePhoto, onRetry = onRetryPhoto)      // A(주인) 화면 → 내가 올린 = owner

    // 협업 사장과 한 줄 논의
    Spacer(Modifier.height(18.dp))
    CollabCommentSection(comments = comments, myPhone = myPhone, busy = commentBusy, onSend = onSendComment)

    // 이 현장 내리기(취소/해제) — DetailBody 의 '그만하기'와 같은 위치·톤.
    Spacer(Modifier.height(14.dp))
    Text("이 현장 내리기", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TossTextTertiary,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onCancel() }.padding(vertical = 11.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/** 증거사진 그리드 — 3열, ＋추가 셀 + 사진 셀. 프로토 .pgrid. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PhotoGrid(
    photos: List<SharedSiteRepository.SharedPhoto>,
    pending: List<CollabPhotoUploadManager.Pending> = emptyList(),   // 올리는 중 썸네일(스피너) — ＋셀 바로 뒤에
    onAdd: () -> Unit,
    onView: (android.graphics.Bitmap) -> Unit,
    myKind: String = "",                                          // "owner"(A) | "partner"(B) — 내가 올린 사진만 ✕ 삭제
    onDelete: (SharedSiteRepository.SharedPhoto) -> Unit = {},
    onRetry: (CollabPhotoUploadManager.Pending) -> Unit = {}       // 🔁 못 올린 썸네일 탭 → 그 한 장만 다시
) {
    // 올리는 중(실패 아닌 썸네일)이 있으면 ＋셀을 잠근다 — 배치 중 다시 고르면 목록이 꼬인다.
    val busy = pending.any { !it.failed }
    val cellMod = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp))
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // ＋ 추가 셀 — 올리는 동안은 못 누르게(배치 중 다시 고르면 썸네일 목록이 꼬임). 진행은 아래 썸네일 스피너가 보여준다.
        Box(
            cellMod.background(CollabPurpleSoft).border(1.dp, Color(0xFFE2D8FB), RoundedCornerShape(12.dp))
                .clickable(enabled = !busy) { onAdd() },
            contentAlignment = Alignment.Center
        ) {
            val plusColor = if (busy) CollabPurple.copy(alpha = 0.45f) else CollabPurple
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("＋", fontSize = 22.sp, color = plusColor, fontWeight = FontWeight.Bold)
                Text("사진", fontSize = 10.sp, color = plusColor, fontWeight = FontWeight.Bold)
            }
        }
        // 💀 올리는 중 — 고른 썸네일을 먼저 띄우고 한 장씩 스피너가 돌다 올라가면 실제 사진으로 바뀐다. (2026-11-03 사장님)
        pending.forEach { pp ->
            // 못 올린 썸네일은 **탭하면 그 한 장만 다시** 올린다 — 카톡처럼(수백 장 다시 안 고름). (2026-11-06 사장님)
            val cellM = if (pp.failed) cellMod.clickable { onRetry(pp) } else cellMod
            Box(cellM.background(AppTheme.colors.surfaceMuted), contentAlignment = Alignment.Center) {
                coil.compose.AsyncImage(
                    model = pp.uri, contentDescription = if (pp.failed) "못 올린 사진 — 눌러서 다시 올리기" else "올리는 중 사진",
                    modifier = Modifier.fillMaxSize(),   // 모서리는 부모 셀(cellMod)이 이미 클립
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
                if (pp.failed) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("↻", fontSize = 22.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            Text("다시 올리기", fontSize = 10.5.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.33f)))
                    androidx.compose.material3.CircularProgressIndicator(
                        color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
        photos.forEach { p ->
            val bmp = p.bitmap
            val mine = myKind.isNotBlank() && p.uploaderKind == myKind   // 내가 올린 사진만 삭제 가능
            if (bmp != null) {
                Box(cellMod.background(AppTheme.colors.surfaceMuted).clickable { onView(bmp) }, contentAlignment = Alignment.BottomStart) {
                    androidx.compose.foundation.Image(
                        bitmap = bmp.asImageBitmap(), contentDescription = p.label ?: "현장 사진",
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                    // 누가 올렸는지(나/주인) 작은 칩
                    Text(
                        if (p.uploaderKind == "owner") "주인" else "나",
                        fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(4.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    // 내가 올린 사진이면 우상단 ✕ 삭제 (탭하면 확인 다이얼로그)
                    if (mine) {
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
                                .clip(RoundedCornerShape(999.dp)).background(Color(0xCC000000))
                                .clickable { onDelete(p) },
                            contentAlignment = Alignment.Center
                        ) { Text("✕", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold) }
                    }
                }
            } else {
                Box(cellMod.background(AppTheme.colors.surfaceMuted), contentAlignment = Alignment.Center) {
                    Text("🖼️", fontSize = 20.sp)
                }
            }
        }
    }
}

/** 진행 단계 큰 버튼(출발/도착/완료) — 공통. (2026-06-21 사장님) */
@Composable private fun StepActionButton(label: String, bg: Color, textColor: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg)
            .clickable { onClick() }.padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, color = textColor, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
}

// ── 작은 컴포넌트들 ──
@Composable private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)
        .border(1.dp, AppTheme.colors.surfaceMuted, RoundedCornerShape(16.dp)).padding(15.dp), content = content)
}

@Composable private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = TossTextTertiary, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 13.5.sp, color = TossTextPrimary, fontWeight = FontWeight.Bold)
    }
}

@Composable private fun SectionSub(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TossTextTertiary,
        modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
}

@Composable private fun Pill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(999.dp)).background(AppTheme.colors.cautionBg).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB8780A))
    }
}
@Composable private fun PillStrong(text: String) {
    Box(Modifier.clip(RoundedCornerShape(999.dp)).background(CollabPurpleSoft).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.categoryText)
    }
}
/**
 * 일당 지급(입금) 계좌 — 협업 수락 후 확인/등록. (2026-06-14 사장님 문구)
 *   등록됨: 마지막 계좌 보여주고 "이 계좌로 올려둘까요? 변경은 [수정]".
 *   미등록: "사장님! 아직 일당 지급 계좌가 등록이 안됐어요!" + 인라인 등록폼(은행 선택+계좌+예금주).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CollabPayoutAccountSection(
    bank: String,
    no: String,
    holder: String,
    onSave: (bank: String, no: String, holder: String) -> Unit
) {
    val registered = no.isNotBlank()
    var editing by remember(registered) { mutableStateOf(!registered) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(AppTheme.colors.primaryBg).border(1.dp, Color(0xFFE2D8FB), RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text("일이 끝난 후 일당 지급계좌를 확인해주세요!", fontSize = 13.5.sp,
            fontWeight = FontWeight.ExtraBold, color = CollabPurple)
        Spacer(Modifier.height(10.dp))
        if (registered && !editing) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White).padding(12.dp)) {
                Text(
                    listOfNotNull(
                        bank.takeIf { it.isNotBlank() },
                        com.detailline.callfollowcrm.presentation.component.formatAccountNo(no).takeIf { it.isNotBlank() }
                    ).joinToString("  "),
                    fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = TossTextPrimary
                )
                if (holder.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text("예금주 $holder", fontSize = 12.5.sp, color = TossTextTertiary)
                }
            }
            Spacer(Modifier.height(9.dp))
            Text("이 계좌로 올려둘까요? 변경을 원하시면 수정 버튼을 누른 후 수정해주세요!",
                fontSize = 12.5.sp, color = Color(0xFF5A4A7A), lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White)
                    .border(1.dp, Color(0xFFCDBEF6), RoundedCornerShape(10.dp))
                    .clickable { editing = true }.padding(horizontal = 16.dp, vertical = 9.dp)
            ) { Text("수정", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = CollabPurple) }
        } else {
            if (!registered) {
                Text("사장님! 아직 일당 지급 계좌가 등록이 안됐어요!\n아래 일당 지급계좌를 등록해주세요!",
                    fontSize = 12.5.sp, color = Color(0xFF5A4A7A), lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
            }
            var fBank by remember { mutableStateOf(bank) }
            var fNo by remember { mutableStateOf(no) }
            var fHolder by remember { mutableStateOf(holder) }
            var bankOpen by remember { mutableStateOf(false) }
            var bankQuery by remember { mutableStateOf("") }
            var showSaveConfirm by remember { mutableStateOf(false) }
            // 계좌 수정 중 뒤로가기 = 화면 나가기가 아니라 '편집만 닫기'. 바꿨으면 저장 물어봄. (2026-06-22 사장님)
            //   registered 일 때만(보여줄 원래 화면이 있을 때). 미등록 신규 입력 땐 기본 뒤로가기.
            BackHandler(enabled = registered) {
                when {
                    bankOpen -> bankOpen = false
                    fBank.trim() != bank.trim() ||
                        fNo.filter { it.isDigit() } != no.filter { it.isDigit() } ||
                        fHolder.trim() != holder.trim() -> showSaveConfirm = true
                    else -> editing = false
                }
            }
            com.detailline.callfollowcrm.presentation.component.BankPickerField(
                label = "은행", bank = fBank, open = bankOpen, query = bankQuery,
                onToggle = { bankOpen = !bankOpen; bankQuery = "" },
                onQuery = { bankQuery = it },
                onPick = { fBank = it; bankOpen = false; bankQuery = "" }
            )
            Spacer(Modifier.height(8.dp))
            com.detailline.callfollowcrm.presentation.component.SheetFieldLabel("계좌번호")
            com.detailline.callfollowcrm.presentation.component.FormattedTextField(
                value = fNo, onValueChange = { fNo = it },
                format = { com.detailline.callfollowcrm.presentation.component.formatAccountNo(it) },
                placeholder = "예: 1234-5678-9012",
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
            )
            Spacer(Modifier.height(8.dp))
            com.detailline.callfollowcrm.presentation.component.SheetFieldLabel("예금주 (선택)")
            com.detailline.callfollowcrm.presentation.component.SheetTextField(
                fHolder, { fHolder = it }, placeholder = "비우면 내 이름"
            )
            Spacer(Modifier.height(12.dp))
            val canSave = fNo.filter { it.isDigit() }.length >= 6 && fBank.isNotBlank()
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (canSave) CollabPurple else TossDivider)
                    .clickable(enabled = canSave) { onSave(fBank, fNo, fHolder); editing = false }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (registered) "계좌 저장" else "이 계좌로 등록",
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
            }
            if (showSaveConfirm) {
                androidx.compose.material3.AlertDialog(
                    containerColor = Color.White,
                    tonalElevation = 0.dp,
                    onDismissRequest = { showSaveConfirm = false },
                    title = { Text("바뀐 계좌를 저장할까요?") },
                    text = { Text("수정한 내용을 저장하지 않고 닫으면 사라져요.") },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            onSave(fBank, fNo, fHolder); showSaveConfirm = false; editing = false
                        }) { Text("저장", color = CollabPurple, fontWeight = FontWeight.Bold) }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            showSaveConfirm = false; editing = false
                        }) { Text("저장 안 함", color = TossTextSecondary) }
                    }
                )
            }
        }
    }
}

/**
 * 빈 화면 카드.
 *
 * 🔴 전엔 ①아이콘이 **회색 민낯 글리프**라 그림이 깨진 것처럼 보였고 ②카드가 **화면 위에 붙어** 아래가 텅 비었고
 *   ③**할 일이 없어** 뭘 해야 현장이 생기는지 안 알려줬다. (2026-09-22 사장님)
 *
 * @param tall 진짜 '아무것도 없음' 이면 화면 가운데로 내린다. 불러오는 중 같은 잠깐짜리는 그대로 위에.
 * @param action 있으면 아래에 할 일 한 줄.
 */
@Composable internal fun EmptyCard(
    title: String,
    sub: String,
    tall: Boolean = false,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(
        Modifier.fillMaxWidth().let { if (tall) it.heightIn(min = 440.dp) else it },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)
                .border(1.dp, AppTheme.colors.surfaceMuted, RoundedCornerShape(16.dp))
                .padding(vertical = 26.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 민낯 글리프 대신 앱의 다른 아이콘들처럼 **둥근 타일 안에**.
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(AppTheme.colors.primaryBg),
                contentAlignment = Alignment.Center
            ) {
                // 협업 「표식」은 사람들(Groups) — 손잡기는 뜻이 안 읽힌다. (2026-10-17 사장님)
                Icon(Icons.Filled.Groups, null, tint = AppTheme.colors.primary, modifier = Modifier.size(23.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = TossTextPrimary)
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(sub, fontSize = 12.5.sp, color = TossTextTertiary, lineHeight = 19.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp))
            }
            if (action != null && onAction != null) {
                Spacer(Modifier.height(15.dp))
                Text(
                    action, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.primary,
                    modifier = Modifier.clip(RoundedCornerShape(11.dp)).background(AppTheme.colors.primaryBg)
                        .clickable { onAction() }.padding(horizontal = 18.dp, vertical = 11.dp)
                )
            }
        }
    }
}

@Composable private fun Stepper(progress: SharedSiteRepository.Progress) {
    // 도달 단계(배정 0·출발 1·도착 2·완료 3). 눈금 그림은 공용 CollabStepper 한 곳(두 벌 금지 §12).
    val reachedIdx = when (progress) {
        SharedSiteRepository.Progress.ASSIGNED -> 0
        SharedSiteRepository.Progress.DEPARTED -> 1
        SharedSiteRepository.Progress.ARRIVED -> 2
        SharedSiteRepository.Progress.COMPLETED -> 3
    }
    com.detailline.callfollowcrm.presentation.component.CollabStepper(reachedIdx)
}

// 날짜 라벨: 오늘/내일/M.d
/**
 * 🏷️ **협업 현장 상태 딱지 — 만드는 자리 하나.** (글자·바탕·글씨색)
 *
 *   전엔 **두 군데에 따로** 적혀 있었다(내가 공유한 쪽 / 공유받은 쪽).
 *   그래서 한쪽엔 「출발·도착」이 있고 한쪽엔 없는 채로 갈라져 있었다.
 *
 *   🗓️ **「지남」** — 그 날이 지났는데 완료를 안 찍은 현장. (2026-10-01 사장님)
 *     9.30 현장이 10월 1일에도 「예정」으로 떠 있었다. **지난 일을 앞일처럼 말하면 안 된다.**
 *     출발·도착까지 찍은 건 그대로 둔다 — 거기서 멈춘 것을 보여주는 게 더 정확하다.
 */
@Composable
internal fun collabStatusTag(
    site: SharedSiteRepository.SharedSite
): Triple<String, Color, Color> = when {
    // 끝난 건 끝난 것 — 날이 지났든 말든 「완료」가 맨 위다.
    site.progress == SharedSiteRepository.Progress.COMPLETED ->
        Triple("완료", AppTheme.colors.doneBg, Color(0xFF0E9F56))
    // 🗓️ **날이 지났는데 안 끝난 것.** 「출발」·「수락 대기」·「예정」보다 이게 먼저다. (2026-10-01 사장님)
    //   9.30 현장에 10월 1일에도 「출발」이 붙어 있으면 **지금 가는 중으로 읽힌다.**
    //   어디까지 갔는지는 카드를 열면 배정·출발·도착·완료 줄에 그대로 있다.
    com.detailline.callfollowcrm.domain.collab.CollabDayCheck.dayPassed(site.scheduledAtMs) ->
        Triple("지남", AppTheme.colors.neutralBg, TossTextTertiary)
    site.status == "pending" ->
        Triple("수락 대기", AppTheme.colors.categoryBg, CollabPurple)
    site.progress == SharedSiteRepository.Progress.DEPARTED ->
        Triple("출발", AppTheme.colors.primaryBg, ProtoBlue)
    site.progress == SharedSiteRepository.Progress.ARRIVED ->
        Triple("도착", AppTheme.colors.primaryBg, ProtoBlue)
    else ->
        Triple("예정", AppTheme.colors.primaryBg, ProtoBlue)
}


/** 표시용 시간 — scheduled_at_ms 에서 추출(자정=null) 우선, 없으면 의미있는 time_label. "00:00" 자정 라벨은 안 보임. */
private fun timeText(site: SharedSiteRepository.SharedSite): String? =
    timeOf(site.scheduledAtMs) ?: site.timeLabel?.takeIf { it.isNotBlank() && it != "00:00" && it != "0:00" }


/** 거절 사유 고르기 시트 (2026-07-08 사장님) — 프리셋 2개 + 기타(메모). 고른 사유는 요청자(A)에게 전달돼 "왜 거절했지?" 궁금증 해소. */
@Composable
private fun DeclineReasonSheet(
    ownerName: String,
    onPick: (String?) -> Unit,   // 사유(기타=메모). null = 사유 없이 거절.
    onDismiss: () -> Unit
) {
    val presets = listOf("일정이 있어요. 다음에 함께 해요!", "너무 멀어요 죄송해요!")
    var etcMode by remember { mutableStateOf(false) }
    var memo by remember { mutableStateOf("") }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp)) {
            val rejHint = com.detailline.callfollowcrm.presentation.component.rememberFirstRunHint("collab_reject_sheet")
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("거절 사유를 알려줄까요?", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TossTextPrimary)
                com.detailline.callfollowcrm.presentation.component.HintInfoDot(rejHint)
            }
            Spacer(Modifier.height(5.dp))
            com.detailline.callfollowcrm.presentation.component.FirstRunHintText(
                rejHint,
                "${ownerName.ifBlank { "요청한" }} 사장님께 전달돼요. 이유를 알면 서로 서운함이 없어요 🙂"
            )
            Spacer(Modifier.height(16.dp))
            if (!etcMode) {
                presets.forEach { r ->
                    ReasonRow(r) { onPick(r) }
                    Spacer(Modifier.height(8.dp))
                }
                ReasonRow("기타 (직접 입력)") { etcMode = true }
                Spacer(Modifier.height(14.dp))
                Text(
                    "사유 없이 거절", fontSize = 13.sp, color = TossTextSecondary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(null) }.padding(vertical = 9.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            } else {
                androidx.compose.material3.OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it.take(100) },
                    placeholder = { Text("거절 사유를 적어주세요", fontSize = 13.sp, color = TossTextTertiary) },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(AppTheme.colors.bg).clickable { etcMode = false }.padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("뒤로", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TossTextSecondary) }
                    val canSend = memo.isNotBlank()
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (canSend) CollabPurple else Color(0xFFD9D3F0))
                            .clickable(enabled = canSend) { onPick(memo.trim()) }.padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("이 사유로 거절", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun ReasonRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(AppTheme.colors.primaryBg).clickable { onClick() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("· $text", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A3E7A), modifier = Modifier.weight(1f))
        Text("›", fontSize = 16.sp, color = CollabPurple, fontWeight = FontWeight.Bold)
    }
}


/**
 * 📅 **그 주 띠** — 일요일~토요일 일곱 칸. 그날 가는 **동네 이름**을 적는다.
 *   (2026-09-30 사장님 "우리 점 찍혀있는 거 이제 안 하기로 한 거 아니니. 주소가 나와야지")
 *   일정 탭 달력이 이미 동네 이름을 쓴다 — 같은 표기로 맞춘다.
 */
@Composable
private fun CollabWeekStrip(
    requestAtMs: Long,
    myJobs: List<com.detailline.callfollowcrm.domain.collab.CollabDayCheck.MyJob>
) {
    val days = remember(requestAtMs, myJobs) {
        val day0 = DateTimeUtils.startOfDay(requestAtMs)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = day0 }
        // 그 주 일요일로 되감는다.
        val back = cal.get(java.util.Calendar.DAY_OF_WEEK) - java.util.Calendar.SUNDAY
        val sunday = day0 - back * DateTimeUtils.DAY_MS
        (0..6).map { i ->
            val d = sunday + i * DateTimeUtils.DAY_MS
            val mine = myJobs.filter { DateTimeUtils.startOfDay(it.startMs) == d }
            val place = mine.firstNotNullOfOrNull { it.place?.takeIf { p -> p.isNotBlank() } }
            // 한 날에 두 곳이면 「수원 +1」 — 칸이 좁다.
            val label = when {
                place == null -> null
                mine.size > 1 -> "$place +${mine.size - 1}"
                else -> place
            }
            Triple(d, label, d == day0)
        }
    }
    val dow = listOf("일", "월", "화", "수", "목", "금", "토")
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            days.forEachIndexed { i, (dayMs, place, isRequest) ->
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = dayMs }
                Column(
                    Modifier.weight(1f).clip(AppShape.sm)
                        .background(if (isRequest) CollabPurple else Color.White)
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(dow[i], style = AppType.caption, fontWeight = FontWeight.Bold,
                        color = if (isRequest) Color.White.copy(alpha = 0.78f) else TossTextTertiary,
                        maxLines = 1)
                    Text("${cal.get(java.util.Calendar.DAY_OF_MONTH)}",
                        style = AppType.label, fontWeight = FontWeight.ExtraBold,
                        color = if (isRequest) Color.White else TossTextPrimary, maxLines = 1)
                    Text(place.orEmpty(), style = AppType.caption, fontWeight = FontWeight.ExtraBold,
                        color = if (isRequest) Color.White else AppTheme.colors.cautionText,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text("그 주에 내가 가는 곳 · 보라 = 요청받은 날",
            style = AppType.caption, color = TossTextTertiary,
            modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

