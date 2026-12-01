from datetime import datetime, timezone
from typing import List, Optional

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import or_
from sqlalchemy.orm import Session

from auth import get_current_user
from chat_ws import (
    broadcast_new_message,
    broadcast_read_receipt,
    chat_manager,
    check_are_friends as _check_are_friends,
    format_chat_time,
    get_user_display_info,
    mark_conversation_read,
)
from database import get_db
from models import ChatMessageDB, ClubDB, ClubMemberDB, FriendshipDB, UserDB, UserProfileDB
from schemas import ChatMessageResponse, ConversationResponse, SendMessageRequest

router = APIRouter(tags=["Chat System"])


def _get_latest_and_unread(conv_id: str, user_id: int, db: Session) -> tuple[Optional[ChatMessageDB], int]:
    latest_msg = (
        db.query(ChatMessageDB)
        .filter(ChatMessageDB.conversation_id == conv_id)
        .order_by(ChatMessageDB.created_at.desc(), ChatMessageDB.id.desc())
        .first()
    )
    unread_cnt = (
        db.query(ChatMessageDB)
        .filter(
            ChatMessageDB.conversation_id == conv_id,
            ChatMessageDB.sender_id != user_id,
            ChatMessageDB.is_read == False,
        )
        .count()
    )
    return latest_msg, unread_cnt


def _build_friend_conversations(current_user: UserDB, db: Session) -> list[ConversationResponse]:
    accepted = (
        db.query(FriendshipDB)
        .filter(
            FriendshipDB.status == "accepted",
            or_(FriendshipDB.requester_id == current_user.id, FriendshipDB.addressee_id == current_user.id),
        )
        .all()
    )
    friend_ids = {f.addressee_id if f.requester_id == current_user.id else f.requester_id for f in accepted}
    if not friend_ids:
        return []

    rows = (
        db.query(UserDB, UserProfileDB)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .filter(UserDB.id.in_(friend_ids))
        .all()
    )
    result: list[ConversationResponse] = []
    for user, profile in rows:
        low, high = sorted([current_user.id, user.id])
        conv_id = f"dm_{low}_{high}"
        latest_msg, unread_cnt = _get_latest_and_unread(conv_id, current_user.id, db)
        name = profile.full_name if (profile and profile.full_name) else user.email.split("@")[0]
        avatar = getattr(user, "avatar_url", None) or (profile.avatar_url if profile else None)
        result.append(
            ConversationResponse(
                conversation_id=conv_id,
                name=name,
                last_message=latest_msg.content if latest_msg else "Chưa có tin nhắn",
                time=format_chat_time(latest_msg.created_at) if latest_msg else "",
                created_at=latest_msg.created_at.isoformat() if latest_msg else "",
                unread_count=unread_cnt,
                is_online=chat_manager.is_online(user.id),
                is_group=False,
                category="friends",
                receiver_id=user.id,
                club_id=None,
                avatar_url=avatar,
            )
        )
    return result


def _build_club_conversations(current_user: UserDB, db: Session) -> list[ConversationResponse]:
    joined_clubs = (
        db.query(ClubDB)
        .join(ClubMemberDB, ClubDB.id == ClubMemberDB.club_id)
        .filter(ClubMemberDB.user_id == current_user.id)
        .all()
    )
    result: list[ConversationResponse] = []
    for club in joined_clubs:
        conv_id = f"club_{club.id}"
        latest_msg, unread_cnt = _get_latest_and_unread(conv_id, current_user.id, db)
        result.append(
            ConversationResponse(
                conversation_id=conv_id,
                name=club.name,
                last_message=latest_msg.content if latest_msg else "Chưa có tin nhắn trong nhóm",
                time=format_chat_time(latest_msg.created_at) if latest_msg else "",
                created_at=latest_msg.created_at.isoformat() if latest_msg else "",
                unread_count=unread_cnt,
                is_online=False,
                is_group=True,
                category="groups",
                receiver_id=None,
                club_id=club.id,
            )
        )
    return result


@router.get("/chat/conversations", response_model=List[ConversationResponse])
async def get_conversations(
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    conversations = _build_friend_conversations(current_user, db) + _build_club_conversations(current_user, db)
    conversations.sort(key=lambda c: (c.created_at or "", c.name), reverse=True)
    return conversations


def _load_sender_lookup(sender_ids: list[int], db: Session) -> tuple[dict[int, str], dict[int, Optional[str]]]:
    names: dict[int, str] = {}
    avatars: dict[int, Optional[str]] = {}
    if not sender_ids:
        return names, avatars
    profiles = (
        db.query(
            UserDB.id,
            UserDB.email,
            UserDB.avatar_url,
            UserProfileDB.full_name,
            UserProfileDB.avatar_url.label("profile_avatar"),
        )
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .filter(UserDB.id.in_(sender_ids))
        .all()
    )
    for uid, email, u_avatar, fn, p_avatar in profiles:
        names[uid] = fn if fn else email.split("@")[0]
        avatars[uid] = u_avatar or p_avatar
    return names, avatars


@router.get("/chat/messages", response_model=List[ChatMessageResponse])
async def get_messages(
    conversation_id: str = Query(..., min_length=1),
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if conversation_id.startswith("dm_"):
        try:
            parts = conversation_id.replace("dm_", "").split("_")
            u1, u2 = int(parts[0]), int(parts[1])
            target_id = u2 if u1 == current_user.id else u1
            if not _check_are_friends(current_user.id, target_id, db):
                raise HTTPException(status_code=403, detail="Hai người chưa kết bạn nên không thể nhắn tin")
        except (ValueError, IndexError):
            pass

    mark_conversation_read(conversation_id, current_user.id, db)

    messages = (
        db.query(ChatMessageDB)
        .filter(ChatMessageDB.conversation_id == conversation_id)
        .order_by(ChatMessageDB.created_at.asc(), ChatMessageDB.id.asc())
        .all()
    )
    sender_names, sender_avatars = _load_sender_lookup(list({m.sender_id for m in messages}), db)
    return [
        ChatMessageResponse(
            id=str(msg.id),
            conversation_id=msg.conversation_id,
            sender_id=msg.sender_id,
            sender_name=sender_names.get(msg.sender_id, "Thành viên"),
            receiver_id=msg.receiver_id,
            club_id=msg.club_id,
            content=msg.content,
            created_at=msg.created_at.isoformat() if msg.created_at else "",
            is_from_me=(msg.sender_id == current_user.id),
            time=format_chat_time(msg.created_at),
            sender_avatar_url=sender_avatars.get(msg.sender_id),
        )
        for msg in messages
    ]


@router.post("/chat/conversations/{conversation_id}/read")
async def read_conversation(
    conversation_id: str,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """Đánh dấu đã đọc tin nhắn đối phương trong hội thoại và phát read_receipt qua WebSocket."""
    updated = mark_conversation_read(conversation_id, current_user.id, db)
    await broadcast_read_receipt(conversation_id, current_user.id, db)
    return {"updated": updated}


def _resolve_rest_target(current_user_id: int, data: SendMessageRequest) -> tuple[str, Optional[int]]:
    conv_id = data.conversation_id
    target_user_id: Optional[int] = data.receiver_id

    if not conv_id:
        if data.receiver_id:
            low, high = sorted([current_user_id, data.receiver_id])
            return f"dm_{low}_{high}", target_user_id
        if data.club_id:
            return f"club_{data.club_id}", None
        raise HTTPException(status_code=400, detail="Thiếu conversation_id, receiver_id hoặc club_id")

    if conv_id.startswith("dm_") and target_user_id is None:
        try:
            parts = conv_id.replace("dm_", "").split("_")
            u1, u2 = int(parts[0]), int(parts[1])
            target_user_id = u2 if u1 == current_user_id else u1
        except (ValueError, IndexError):
            pass
    return conv_id, target_user_id


@router.post("/chat/messages", response_model=ChatMessageResponse, status_code=status.HTTP_201_CREATED)
async def send_message(
    data: SendMessageRequest,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    conv_id, target_user_id = _resolve_rest_target(current_user.id, data)
    if target_user_id is not None and target_user_id != current_user.id:
        if not _check_are_friends(current_user.id, target_user_id, db):
            raise HTTPException(status_code=403, detail="Hai người chưa kết bạn nên không thể nhắn tin")

    new_msg = ChatMessageDB(
        conversation_id=conv_id,
        sender_id=current_user.id,
        receiver_id=data.receiver_id,
        club_id=data.club_id,
        content=data.content.strip(),
        created_at=datetime.now(timezone.utc).replace(tzinfo=None),
        is_read=False,
    )
    db.add(new_msg)
    db.commit()
    db.refresh(new_msg)

    sender_name, sender_avatar = get_user_display_info(current_user, db)
    await broadcast_new_message(new_msg, sender_name, sender_avatar, db)

    return ChatMessageResponse(
        id=str(new_msg.id),
        conversation_id=new_msg.conversation_id,
        sender_id=new_msg.sender_id,
        sender_name=sender_name,
        receiver_id=new_msg.receiver_id,
        club_id=new_msg.club_id,
        content=new_msg.content,
        created_at=new_msg.created_at.isoformat(),
        is_from_me=True,
        time=format_chat_time(new_msg.created_at),
        sender_avatar_url=sender_avatar,
    )
