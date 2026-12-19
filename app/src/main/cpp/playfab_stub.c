
#include <stdint.h>

#define PF_FAIL(name) \
    __attribute__((visibility("default"))) \
    int32_t name(void) { \
        return (int32_t)0x80004005u; \
    }

PF_FAIL(PFMultiplayerInitialize)
PF_FAIL(PFMultiplayerUninitialize)
PF_FAIL(PFMultiplayerSetEntityToken)
PF_FAIL(PFMultiplayerStartProcessingLobbyStateChanges)
PF_FAIL(PFMultiplayerFinishProcessingLobbyStateChanges)
PF_FAIL(PFMultiplayerGetErrorMessage)
PF_FAIL(PFMultiplayerCreateAndJoinLobby)
PF_FAIL(PFMultiplayerJoinLobby)
PF_FAIL(PFMultiplayerJoinArrangedLobby)
PF_FAIL(PFMultiplayerConnectToLobby)
PF_FAIL(PFMultiplayerFindLobbies)
PF_FAIL(PFMultiplayerStartListeningForLobbyInvites)
PF_FAIL(PFMultiplayerStopListeningForLobbyInvites)
PF_FAIL(PFLobbyAddMember)
PF_FAIL(PFLobbyForceRemoveMember)
PF_FAIL(PFLobbyGetAccessPolicy)
PF_FAIL(PFLobbyGetLobbyId)
PF_FAIL(PFLobbyGetLobbyProperty)
PF_FAIL(PFLobbyGetMaxMemberCount)
PF_FAIL(PFLobbyGetMemberConnectionStatus)
PF_FAIL(PFLobbyGetMemberProperty)
PF_FAIL(PFLobbyGetMembers)
PF_FAIL(PFLobbyGetOwner)
PF_FAIL(PFLobbyGetServerProperty)
PF_FAIL(PFLobbyLeave)
PF_FAIL(PFLobbySendInvite)
