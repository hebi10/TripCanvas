# 장소 검색과 이동 경로 검토

2026-12-12 · [이슈 #50](https://github.com/hebi10/TripCanvas/issues/50)

## 이번 버전

직접 등록과 여행별 저장 장소 검색을 유지합니다. 좌표를 입력해야 지도 핀이 나타나는 이유를 등록 화면에 설명합니다. 지도는 기존 MapLibre와 OpenFreeMap을 유지하고, 이동 구간은 일정 순서대로 표시합니다. 공급자 연결 전에는 거리와 예상 시간을 표시하지 않습니다. 개발용 공개 데모를 Play 빌드에서 호출하지 않습니다.

## 공급자 비교

| 후보 | 적합성 및 제약 | 판단 |
| --- | --- | --- |
| [Geoapify Geocoding](https://www.geoapify.com/geocoding-api/)과 [Routing](https://www.geoapify.com/routing-api/) | 주소·위치 데이터 저장을 지원합니다. 차량·자전거·도보·대중교통 모드의 한국과 일본 실제 지원 범위는 표본 검증이 필요합니다. [무료 요금제](https://www.geoapify.com/pricing/)는 하루 3,000 크레딧이며 출처 표시와 속도 제한이 적용됩니다. 크레딧과 요청 횟수는 다를 수 있습니다. | 기존 지도와 병행할 첫 검토 후보입니다. 명소 검색 결과·사진의 저장 권리는 주소 검색과 별도로 확인합니다. |
| [Google Places](https://developers.google.com/maps/documentation/places/web-service/policies)와 [Google Routes](https://developers.google.com/maps/documentation/routes/policies) | 지도 표시 시 Google 지도 관련 요건, 결과 저장·캐시와 출처 제한이 있습니다. [경로 과금](https://developers.google.com/maps/documentation/routes/usage-and-billing)은 청구 계정과 한도 관리가 필요합니다. | 현재의 지도 핀과 영구 저장에 그대로 연결하지 않습니다. |
| [Photon 공개 데모](https://github.com/komoot/photon/blob/master/README.md) | 요청량 제한 및 차단 가능성이 있고 경로 계산을 제공하지 않습니다. | 수동 디버그 검색에 한정합니다. |

## 연결 전 확인

1. 서울·제주·도쿄·후쿠오카에서 한글·현지어 이름과 도로명 주소를 구분해 확인합니다. 저장과 출처 표기의 허용 범위, 국가 및 이동수단별 지원 여부를 기록합니다.
2. 선택한 구간만 동의를 받고 인증된 서버를 거칩니다. 앱에는 키를 넣지 않습니다. 호출 상한, 좌표 로그 최소화, 취소와 중복 요청 차단을 확인합니다. 공급자·계정·요금 승인 전에는 외부 서버를 생성하지 않습니다.
3. 좌표 누락, 만료된 결과, 오프라인, 미지원 지역, 429와 시간 초과에는 실제 수치로 오인할 값이 없어야 합니다. 기존 일정 순서와 사용자가 저장한 장소는 유지합니다.
4. 실제 응답·출처·조회 시각과 개인정보 고지를 검증합니다. 이 검토에서 서비스 가입·외부 좌표 전송·요금 발생·운영 서버 배포는 하지 않았습니다.
