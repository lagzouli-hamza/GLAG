package com.glag.gmaildashboard.dto;

/**
 * SPF, DKIM and DMARC verdicts as evaluated by Gmail when the message arrived.
 * A null EmailAuthDto on a message means Gmail recorded no verdict for it.
 */
public record EmailAuthDto(
        String spf,
        String spfDomain,
        String dkim,
        String dkimDomain,
        String dmarc
) {
}
