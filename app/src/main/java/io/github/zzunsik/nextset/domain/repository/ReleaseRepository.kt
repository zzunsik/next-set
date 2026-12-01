package io.github.zzunsik.nextset.domain.repository

/** 배포한 릴리스를 읽는 곳(UPD-03). 앱에서 네트워크에 접속하는 곳은 이 저장소의 구현 하나다(DATA-02). */
interface ReleaseRepository {
    /**
     * 최신 정식 릴리스의 태그(예: `v0.2.0`). 네트워크가 없거나 응답을 읽지 못하면 null이다(UPD-06).
     * 요청에는 앱의 기록과 설정을 싣지 않는다.
     */
    suspend fun latestReleaseTag(): String?
}
