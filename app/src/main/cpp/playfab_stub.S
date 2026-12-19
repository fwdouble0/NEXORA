
.text
.p2align 2

.macro PF_FAIL name
.global \name
.type \name, %function
\name:
    movz w0, #0x4005
    movk w0, #0x8000, lsl #16
    ret
.size \name, .-\name
.endm

PF_FAIL PFMultiplayerInitialize
PF_FAIL PFMultiplayerUninitialize
PF_FAIL PFMultiplayerSetEntityToken
PF_FAIL PFMultiplayerStartProcessingLobbyStateChanges
PF_FAIL PFMultiplayerFinishProcessingLobbyStateChanges
PF_FAIL PFMultiplayerGetErrorMessage
PF_FAIL PFMultiplayerCreateAndJoinLobby
PF_FAIL PFMultiplayerJoinLobby
PF_FAIL PFMultiplayerJoinArrangedLobby
PF_FAIL PFMultiplayerConnectToLobby
PF_FAIL PFMultiplayerFindLobbies
PF_FAIL PFMultiplayerStartListeningForLobbyInvites
PF_FAIL PFMultiplayerStopListeningForLobbyInvites
PF_FAIL PFLobbyAddMember
PF_FAIL PFLobbyForceRemoveMember
PF_FAIL PFLobbyGetAccessPolicy
PF_FAIL PFLobbyGetLobbyId
PF_FAIL PFLobbyGetLobbyProperty
PF_FAIL PFLobbyGetMaxMemberCount
PF_FAIL PFLobbyGetMemberConnectionStatus
PF_FAIL PFLobbyGetMemberProperty
PF_FAIL PFLobbyGetMembers
PF_FAIL PFLobbyGetOwner
PF_FAIL PFLobbyGetServerProperty
PF_FAIL PFLobbyLeave
PF_FAIL PFLobbySendInvite

.section .note.GNU-stack,"",%progbits
