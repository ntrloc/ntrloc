package org.ntrloc.graph.db.partition.register.event;

// Implemented by beans that react to items attaching and detaching binaries. Registration is Spring's @EventListener (or
// @TransactionalEventListener) on the implementing method, as with BinaryContentListener.
public interface ItemBinaryLinkListener {

    void onItemBinaryLinkEvent(ItemBinaryLinkEvent event);
}
