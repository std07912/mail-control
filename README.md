# 정산자료 전송 도우미

문서를 정리하고 네이버 메일로 나누어 보내는 개인용 앱입니다.

**[Android 새 버전 다운로드 · 압축파일 10MB 자동 메일 구성](https://github.com/std07912/mail-control/releases/download/v0.5.1-preview/app-preview.apk)**

**정산전송 새버전 v0.5.0은 삭제 없이 업데이트**할 수 있습니다. 이전 v0.4.1 앱과는 별도 설치입니다. 기존 앱과 이력은 유지되며, 새 앱에서 네이버 계정을 한 번 저장해야 합니다.

1. **설정:** 네이버 계정·앱 비밀번호를 저장하고 SMTP 연결을 테스트합니다.
2. **파일:** 보낼 ZIP·분할 조각을 순서와 관계없이 선택하고 **선택 압축파일 자동 메일 구성 · 10MB**를 누릅니다.
3. **ZIP 원본:** ZIP 미리보기 → 소용량 ZIP 만들기 → **압축 후 메일 목록까지 자동 구성**도 가능합니다.
4. **검토·승인:** 수신자·제목·전체 첨부를 확인하면 순차 발송합니다. 완료 내역은 이력에서 확인합니다.

첨부 합계 최대 **10MB**, 기본 발송 간격 **30초·최소 10초**입니다. 실제 MIME 크기도 검사하며 기관의 승인 형식·전체 메시지 한도를 따릅니다.

[새 기능·설치·검증 안내](AUTO_ARCHIVE_MAIL.md) · [기존 앱 v0.4.1](https://github.com/std07912/mail-control/releases/download/v0.4.1-debug/app-debug.apk) · [Windows 기존 버전](https://github.com/std07912/mail-control/releases/download/windows-v0.1.1/SettlementMail-Windows-x64.zip)

[50MB 더미 PDF 테스트 파일](https://github.com/std07912/mail-control/releases/download/test-files-v1/pdf_split_test_50MB.pdf) · [기존 사용 설명서](USER_GUIDE.md) · [개발 안내](DEVELOPMENT.md)

v0.5.1: 조각 누락·순번 확인은 안내로만 표시하며 선택한 파일의 전송을 막지 않습니다. 압축 해제에는 수신자가 전체 조각을 갖고 있어야 합니다.
